package org.katacr.kafurnace.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceExtraction;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.furnace.VirtualFurnace;
import org.katacr.kafurnace.storage.FurnaceRepository;

/** 管理每名玩家最多十座虚拟熔炉的事务、后台推进和持久化。 */
public final class FurnaceService implements AutoCloseable {
    public static final int ABSOLUTE_MAX_FURNACES = 10;

    private final Map<UUID, VirtualFurnace> furnacesById = new ConcurrentHashMap<>();
    private final FurnaceEngine engine;
    private final FurnaceRepository repository;
    private final int maxFurnaces;
    private final boolean crossServer;
    private final Set<UUID> loadedOwners = ConcurrentHashMap.newKeySet();
    private final Set<UUID> writableOwners = ConcurrentHashMap.newKeySet();
    private final Set<UUID> pendingLoads = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ExecutorService loadExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "KaFurnace-owner-loader");
                thread.setDaemon(true);
                return thread;
            });

    /** 从仓库加载已有熔炉，并使用十座上限。 */
    public FurnaceService(FurnaceEngine engine, FurnaceRepository repository) {
        this(engine, repository, System.currentTimeMillis(), ABSOLUTE_MAX_FURNACES, false);
    }

    /** 从仓库加载已有熔炉，并把未知停机区间重设为离线暂停。 */
    public FurnaceService(FurnaceEngine engine, FurnaceRepository repository, long loadedAt) {
        this(engine, repository, loadedAt, ABSOLUTE_MAX_FURNACES, false);
    }

    /** 从仓库加载已有熔炉并应用配置后的玩家持有上限。 */
    public FurnaceService(
            FurnaceEngine engine,
            FurnaceRepository repository,
            long loadedAt,
            int maxFurnaces
    ) {
        this(engine, repository, loadedAt, maxFurnaces, false);
    }

    /**
     * 创建服务。crossServer 为 true 时不在启动阶段加载全部玩家，
     * 改为玩家登录或访问时按 owner 从数据库加载，并在退出时阻塞写回。
     */
    public FurnaceService(
            FurnaceEngine engine,
            FurnaceRepository repository,
            long loadedAt,
            int maxFurnaces,
            boolean crossServer
    ) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.repository = Objects.requireNonNull(repository, "repository");
        if (maxFurnaces < 1 || maxFurnaces > ABSOLUTE_MAX_FURNACES) {
            throw new IllegalArgumentException("maxFurnaces must be between 1 and " + ABSOLUTE_MAX_FURNACES);
        }
        this.maxFurnaces = maxFurnaces;
        this.crossServer = crossServer;
        if (!crossServer) {
            for (FurnaceData data : repository.loadAll()) {
                VirtualFurnace restored = VirtualFurnace.restore(data);
                if (engine.rebaseAsOffline(restored, loadedAt)) {
                    repository.save(restored.data());
                }
                furnacesById.put(data.furnaceId(), restored);
                loadedOwners.add(data.ownerId());
                writableOwners.add(data.ownerId());
            }
        }
    }

    /** 返回当前是否启用跨服按需加载模式。 */
    public boolean isCrossServer() {
        return crossServer;
    }

    /**
     * 按 owner 从数据库加载或重载其全部熔炉。
     * writable 为 true 时该玩家数据参与后台推进和写回，false 时仅作为只读缓存。
     */
    public synchronized void loadOwner(UUID ownerId, long now, boolean writable) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (!crossServer) {
            return;
        }
        loadOwnerInternal(ownerId, now, writable);
    }

    /** 在持有服务监视器时执行一次加载或重载。 */
    private void loadOwnerInternal(UUID ownerId, long now, boolean writable) {
        removeOwnerFromMemory(ownerId);
        for (FurnaceData data : repository.loadOwner(ownerId)) {
            VirtualFurnace restored = VirtualFurnace.restore(data);
            if (engine.rebaseAsOffline(restored, now)) {
                repository.save(restored.data());
            }
            furnacesById.put(data.furnaceId(), restored);
        }
        loadedOwners.add(ownerId);
        if (writable) {
            writableOwners.add(ownerId);
        } else {
            writableOwners.remove(ownerId);
        }
    }

    /**
     * 阻塞写回该 owner 的全部熔炉，数据库确认成功后从内存释放。
     * 写入失败时抛出异常并保留内存状态，等待后续检查点重试。
     */
    public synchronized void releaseOwner(UUID ownerId, long now) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (!crossServer || !loadedOwners.contains(ownerId)) {
            return;
        }
        List<FurnaceData> snapshots = snapshotOwnerForWrite(ownerId, now, false);
        if (!snapshots.isEmpty()) {
            repository.saveCriticalAll(snapshots);
        }
        removeOwnerFromMemory(ownerId);
    }

    /** 将该 owner 全部熔炉的当前状态排入普通写入队列，不阻塞调用方。 */
    public void persistOwner(UUID ownerId) {
        if (crossServer && !writableOwners.contains(ownerId)) {
            return;
        }
        for (VirtualFurnace furnace : ownedFurnaces(ownerId)) {
            synchronized (furnace) {
                repository.save(furnace.data());
            }
        }
    }

    /** 结算并返回该 owner 全部熔炉的不可变快照，供阻塞写入使用。 */
    private List<FurnaceData> snapshotOwnerForWrite(UUID ownerId, long now, boolean ownerOnline) {
        List<FurnaceData> snapshots = new ArrayList<>();
        for (VirtualFurnace furnace : ownedFurnaces(ownerId)) {
            synchronized (furnace) {
                engine.advance(furnace, now, ownerOnline);
                snapshots.add(furnace.data());
            }
        }
        return snapshots;
    }

    /** 从内存移除指定 owner 的全部熔炉及其持有标记。 */
    private void removeOwnerFromMemory(UUID ownerId) {
        furnacesById.values().removeIf(furnace -> furnace.ownerId().equals(ownerId));
        loadedOwners.remove(ownerId);
        writableOwners.remove(ownerId);
    }

    /** 判断该 owner 是否可由本服写回；单服模式下所有已加载玩家都可写。 */
    private boolean isWritableOwner(UUID ownerId) {
        return !crossServer || writableOwners.contains(ownerId);
    }

    /** 写事务前确保跨服模式下的 owner 已作为可写数据加载。 */
    private synchronized void ensureWritableOwner(UUID ownerId, long now) {
        if (!crossServer || writableOwners.contains(ownerId)) {
            return;
        }
        loadOwnerInternal(ownerId, now, true);
    }

    /** 只读访问前异步加载跨服模式下的 owner，避免在请求线程阻塞读库。 */
    private void ensureReadOnlyOwner(UUID ownerId) {
        if (!crossServer || loadedOwners.contains(ownerId)) {
            return;
        }
        if (!pendingLoads.add(ownerId)) {
            return;
        }
        loadExecutor.execute(() -> {
            try {
                synchronized (this) {
                    if (!loadedOwners.contains(ownerId)) {
                        loadOwnerInternal(ownerId, System.currentTimeMillis(), false);
                    }
                }
            } finally {
                pendingLoads.remove(ownerId);
            }
        });
    }

    /** 获取玩家第一座熔炉；尚不存在时免费创建第一座普通熔炉。 */
    public FurnaceSnapshot getOrCreate(UUID ownerId, long now) {
        return firstOrCreate(ownerId, now).snapshot();
    }

    /** 免费补足玩家首次可领取的普通熔炉数量，不删除或替换任何已有熔炉。 */
    public synchronized List<FurnaceSnapshot> ensureInitialFurnaces(UUID ownerId, int count, long now) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (count < 0 || count > maxFurnaces) {
            throw new IllegalArgumentException("count must be between 0 and " + maxFurnaces);
        }
        while (ownedFurnaces(ownerId).size() < count) {
            if (purchase(ownerId, now).isEmpty()) {
                break;
            }
        }
        return list(ownerId);
    }

    /** 返回玩家按稳定序号排序的全部熔炉快照。 */
    public List<FurnaceSnapshot> list(UUID ownerId) {
        ensureReadOnlyOwner(ownerId);
        return ownedFurnaces(ownerId).stream().map(VirtualFurnace::snapshot).toList();
    }

    /** 创建玩家下一座普通熔炉；达到上限时返回空。 */
    public synchronized Optional<FurnaceSnapshot> purchase(UUID ownerId, long now) {
        Objects.requireNonNull(ownerId, "ownerId");
        ensureWritableOwner(ownerId, now);
        List<VirtualFurnace> owned = ownedFurnaces(ownerId);
        if (owned.size() >= maxFurnaces) {
            return Optional.empty();
        }
        boolean[] used = new boolean[maxFurnaces + 1];
        for (VirtualFurnace furnace : owned) {
            if (furnace.furnaceIndex() <= maxFurnaces) {
                used[furnace.furnaceIndex()] = true;
            }
        }
        int index = 1;
        while (index <= maxFurnaces && used[index]) {
            index++;
        }
        if (index > maxFurnaces) {
            return Optional.empty();
        }
        VirtualFurnace created = VirtualFurnace.create(ownerId, index, FurnaceType.FURNACE, now);
        synchronized (created) {
            furnacesById.put(created.furnaceId(), created);
            loadedOwners.add(ownerId);
            writableOwners.add(ownerId);
            try {
                repository.saveCritical(created.data());
            } catch (RuntimeException exception) {
                furnacesById.remove(created.furnaceId(), created);
                throw exception;
            }
        }
        return Optional.of(created.snapshot());
    }

    /** 返回玩家下一座可购买熔炉的稳定序号，达到上限时返回空。 */
    public synchronized Optional<Integer> nextPurchasableIndex(UUID ownerId) {
        List<VirtualFurnace> owned = ownedFurnaces(ownerId);
        if (owned.size() >= maxFurnaces) {
            return Optional.empty();
        }
        boolean[] used = new boolean[maxFurnaces + 1];
        for (VirtualFurnace furnace : owned) {
            if (furnace.furnaceIndex() <= maxFurnaces) {
                used[furnace.furnaceIndex()] = true;
            }
        }
        for (int index = 1; index <= maxFurnaces; index++) {
            if (!used[index]) {
                return Optional.of(index);
            }
        }
        return Optional.empty();
    }

    /** 在熔炉完全空置时切换设备类型，并返回明确的操作状态。 */
    public FurnaceTypeChange changeType(
            UUID ownerId,
            UUID furnaceId,
            FurnaceType newType,
            long now
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = owned(ownerId, furnaceId).orElse(null);
        if (furnace == null) {
            return FurnaceTypeChange.NOT_FOUND;
        }
        synchronized (furnace) {
            FurnaceData before = furnace.data();
            boolean advanced = engine.advance(furnace, now, true);
            if (furnace.type() == newType) {
                saveRejectedTypeChangeAdvance(furnace, advanced);
                return FurnaceTypeChange.SAME_TYPE;
            }
            if (!furnace.isCompletelyEmpty()) {
                saveRejectedTypeChangeAdvance(furnace, advanced);
                return FurnaceTypeChange.NOT_EMPTY;
            }
            furnace.changeType(newType, now);
            persistCriticalOrRestore(furnace, before);
        }
        return FurnaceTypeChange.SUCCESS;
    }

    /** 供后续升级系统原子替换一座熔炉的预留等级，并立即持久化。 */
    public Optional<FurnaceSnapshot> updateUpgrades(
            UUID ownerId,
            UUID furnaceId,
            FurnaceUpgradeState upgrades,
            long now
    ) {
        UpgradeUpdate result = changeUpgrades(ownerId, furnaceId, upgrades, now);
        return result == UpgradeUpdate.NOT_FOUND ? Optional.empty() : snapshot(ownerId, furnaceId);
    }

    /** 原子结算并替换升级状态；降级会锁住非空槽位时拒绝操作。 */
    public UpgradeUpdate changeUpgrades(
            UUID ownerId,
            UUID furnaceId,
            FurnaceUpgradeState upgrades,
            long now
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = owned(ownerId, furnaceId).orElse(null);
        if (furnace == null) {
            return UpgradeUpdate.NOT_FOUND;
        }
        synchronized (furnace) {
            FurnaceData before = furnace.data();
            engine.advance(furnace, now, true);
            if (!canApplySlotLevels(furnace, upgrades)) {
                if (furnace.data().revision() != before.revision()) {
                    repository.save(furnace.data());
                }
                return UpgradeUpdate.LOCKED_SLOT_NOT_EMPTY;
            }
            furnace.replaceUpgrades(upgrades, now);
            persistCriticalOrRestore(furnace, before);
            return UpgradeUpdate.SUCCESS;
        }
    }

    /** 结算玩家第一座熔炉，供未指定主菜单目标的打开流程使用。 */
    public FurnaceSnapshot settleOnline(UUID ownerId, long now) {
        VirtualFurnace furnace = firstOrCreate(ownerId, now);
        return settleOnline(ownerId, furnace.furnaceId(), now);
    }

    /** 在库存事务前按 ID 结算指定熔炉。 */
    public FurnaceSnapshot settleOnline(UUID ownerId, UUID furnaceId, long now) {
        return settle(ownerId, furnaceId, now, true);
    }

    /** 按所有者真实在线状态结算指定熔炉，供授权的代管界面使用。 */
    public FurnaceSnapshot settle(UUID ownerId, UUID furnaceId, long now, boolean ownerOnline) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = requireOwned(ownerId, furnaceId);
        synchronized (furnace) {
            if (engine.advance(furnace, now, ownerOnline)) {
                repository.save(furnace.data());
            }
            return furnace.snapshot();
        }
    }

    /** 替换玩家第一座熔炉的主原料槽。 */
    public FurnaceSnapshot replaceInput(UUID ownerId, ItemStack input, long now) {
        VirtualFurnace furnace = firstOrCreate(ownerId, now);
        return replaceInput(ownerId, furnace.furnaceId(), input, now);
    }

    /** 替换指定熔炉的虚拟原料槽。 */
    public FurnaceSnapshot replaceInput(UUID ownerId, UUID furnaceId, ItemStack input, long now) {
        return replaceInput(ownerId, furnaceId, 0, input, now);
    }

    /** 替换指定熔炉的一个已解锁逻辑原料槽。 */
    public FurnaceSnapshot replaceInput(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            ItemStack input,
            long now
    ) {
        return replaceInput(ownerId, furnaceId, slotIndex, input, now, true);
    }

    /** 按所有者真实在线状态结算并替换一个原料槽，供授权的代管界面使用。 */
    public FurnaceSnapshot replaceInput(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            ItemStack input,
            long now,
            boolean ownerOnline
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = requireOwned(ownerId, furnaceId);
        synchronized (furnace) {
            if (slotIndex < 0 || slotIndex >= furnace.upgrades().inputSlotLevel()) {
                throw new IllegalArgumentException("input slot is not unlocked");
            }
            FurnaceData before = furnace.data();
            engine.advance(furnace, now, ownerOnline);
            furnace.replaceInput(slotIndex, input, now);
            engine.advance(furnace, now, ownerOnline);
            persistCriticalOrRestore(furnace, before);
            return furnace.snapshot();
        }
    }

    /** 替换玩家第一座熔炉的主燃料槽。 */
    public FurnaceSnapshot replaceFuel(UUID ownerId, ItemStack fuel, long now) {
        VirtualFurnace furnace = firstOrCreate(ownerId, now);
        return replaceFuel(ownerId, furnace.furnaceId(), fuel, now);
    }

    /** 替换指定熔炉的虚拟燃料槽。 */
    public FurnaceSnapshot replaceFuel(UUID ownerId, UUID furnaceId, ItemStack fuel, long now) {
        return replaceFuel(ownerId, furnaceId, 0, fuel, now);
    }

    /** 替换指定熔炉的一个已解锁逻辑燃料槽。 */
    public FurnaceSnapshot replaceFuel(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            ItemStack fuel,
            long now
    ) {
        return replaceFuel(ownerId, furnaceId, slotIndex, fuel, now, true);
    }

    /** 按所有者真实在线状态结算并替换一个燃料槽，供授权的代管界面使用。 */
    public FurnaceSnapshot replaceFuel(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            ItemStack fuel,
            long now,
            boolean ownerOnline
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = requireOwned(ownerId, furnaceId);
        synchronized (furnace) {
            if (slotIndex < 0 || slotIndex >= furnace.upgrades().fuelSlotLevel()) {
                throw new IllegalArgumentException("fuel slot is not unlocked");
            }
            FurnaceData before = furnace.data();
            engine.advance(furnace, now, ownerOnline);
            furnace.replaceFuel(slotIndex, fuel, now);
            persistCriticalOrRestore(furnace, before);
            return furnace.snapshot();
        }
    }

    /** 从玩家第一座熔炉的主产物槽提取物品与经验。 */
    public Optional<FurnaceExtraction> extractOutput(UUID ownerId, int amount, long now) {
        VirtualFurnace furnace = firstOrCreate(ownerId, now);
        return extractOutput(ownerId, furnace.furnaceId(), amount, now);
    }

    /** 从指定熔炉提取产物和对应经验。 */
    public Optional<FurnaceExtraction> extractOutput(
            UUID ownerId,
            UUID furnaceId,
            int amount,
            long now
    ) {
        return extractOutput(ownerId, furnaceId, 0, amount, now);
    }

    /** 从指定熔炉的一个已解锁逻辑产物槽提取物品与经验。 */
    public Optional<FurnaceExtraction> extractOutput(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            int amount,
            long now
    ) {
        return extractOutput(ownerId, furnaceId, slotIndex, amount, now, true);
    }

    /** 按所有者真实在线状态结算并提取产物，供授权的代管界面使用。 */
    public Optional<FurnaceExtraction> extractOutput(
            UUID ownerId,
            UUID furnaceId,
            int slotIndex,
            int amount,
            long now,
            boolean ownerOnline
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = requireOwned(ownerId, furnaceId);
        synchronized (furnace) {
            if (slotIndex < 0 || slotIndex >= furnace.upgrades().outputSlotLevel()) {
                throw new IllegalArgumentException("output slot is not unlocked");
            }
            FurnaceData before = furnace.data();
            boolean advanced = engine.advance(furnace, now, ownerOnline);
            Optional<FurnaceExtraction> extraction = furnace.extractOutput(slotIndex, amount, now);
            if (extraction.isPresent()) {
                persistCriticalOrRestore(furnace, before);
            } else if (advanced) {
                repository.save(furnace.data());
            }
            return extraction;
        }
    }

    /** 对玩家第一座熔炉执行显示物守恒扣除。 */
    public int forfeitDisplayedItem(UUID ownerId, ItemStack item, int amount, long now) {
        VirtualFurnace furnace = firstOrCreate(ownerId, now);
        return forfeitDisplayedItem(ownerId, furnace.furnaceId(), item, amount, now);
    }

    /** 对指定熔炉执行显示物守恒扣除。 */
    public int forfeitDisplayedItem(
            UUID ownerId,
            UUID furnaceId,
            ItemStack item,
            int amount,
            long now
    ) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = requireOwned(ownerId, furnaceId);
        synchronized (furnace) {
            FurnaceData before = furnace.data();
            int forfeited = furnace.forfeitDisplayedItem(item, amount, now);
            if (forfeited > 0) {
                persistCriticalOrRestore(furnace, before);
            }
            return forfeited;
        }
    }

    /** 返回玩家第一座现有熔炉快照。 */
    public Optional<FurnaceSnapshot> snapshot(UUID ownerId) {
        ensureReadOnlyOwner(ownerId);
        return ownedFurnaces(ownerId).stream().findFirst().map(VirtualFurnace::snapshot);
    }

    /** 按所有者和熔炉 ID 返回现有快照。 */
    public Optional<FurnaceSnapshot> snapshot(UUID ownerId, UUID furnaceId) {
        ensureReadOnlyOwner(ownerId);
        return owned(ownerId, furnaceId).map(VirtualFurnace::snapshot);
    }

    /** 按所有者和一基稳定序号返回熔炉快照。 */
    public Optional<FurnaceSnapshot> snapshotByIndex(UUID ownerId, int furnaceIndex) {
        ensureWritableOwner(ownerId, System.currentTimeMillis());
        return ownedFurnaces(ownerId).stream()
                .filter(furnace -> furnace.furnaceIndex() == furnaceIndex)
                .findFirst()
                .map(VirtualFurnace::snapshot);
    }

    /** 原子认领一次尚未通知的完成批次，成功时立即持久化防止重复通知。 */
    public Optional<FurnaceSnapshot> claimCompletionNotification(UUID ownerId, UUID furnaceId, long now) {
        ensureWritableOwner(ownerId, now);
        VirtualFurnace furnace = owned(ownerId, furnaceId).orElse(null);
        if (furnace == null) {
            return Optional.empty();
        }
        synchronized (furnace) {
            FurnaceData data = furnace.data();
            if (!data.upgrades().completionNotificationEnabled()
                    || data.completedBatchCycle() <= data.notifiedBatchCycle()) {
                return Optional.empty();
            }
            FurnaceData claimed = new FurnaceData(
                    data.furnaceId(), data.ownerId(), data.state(), data.input(), data.fuel(), data.output(),
                    data.processingResult(), data.recipeKey(),
                    data.cookProgressMillis(), data.cookDurationMillis(), data.burnRemainingMillis(),
                    data.currentFuelDurationMillis(), data.lastAdvancedAt(), data.cycle(), data.settledCycle(),
                    data.revision() + 1L, now, data.processingExperiencePerItem(), data.outputExperience(),
                    data.type(), data.furnaceIndex(), data.upgrades(), data.additionalInputs(),
                    data.additionalFuels(), data.additionalOutputs(), data.additionalOutputExperiences(),
                    data.processingInputSlot(),
                    data.completedBatchCycle(), data.completedBatchCycle()
            );
            furnace.restoreData(claimed);
            persistCriticalOrRestore(furnace, data);
            return Optional.of(furnace.snapshot());
        }
    }

    /** 推进全部熔炉并返回发生变化、需要刷新界面的快照。 */
    public List<FurnaceSnapshot> advanceAll(long now, Predicate<UUID> ownerOnline) {
        List<FurnaceSnapshot> changed = new ArrayList<>();
        for (VirtualFurnace furnace : furnacesById.values()) {
            if (!isWritableOwner(furnace.ownerId())) {
                continue;
            }
            boolean online = ownerOnline.test(furnace.ownerId());
            if (!online && furnace.isPausedOffline()) {
                continue;
            }
            synchronized (furnace) {
                FurnaceData before = furnace.data();
                if (engine.advance(furnace, now, online)) {
                    FurnaceData after = furnace.data();
                    if (requiresImmediateSave(before, after)) {
                        repository.save(after);
                    }
                    changed.add(furnace.snapshot());
                }
            }
        }
        return changed;
    }

    /** 在退出事件中暂停玩家全部熔炉，并返回第一座快照。 */
    public Optional<FurnaceSnapshot> pause(UUID ownerId, long now) {
        List<VirtualFurnace> owned = ownedFurnaces(ownerId);
        for (VirtualFurnace furnace : owned) {
            synchronized (furnace) {
                if (engine.advance(furnace, now, false)) {
                    repository.save(furnace.data());
                }
            }
        }
        return owned.stream().findFirst().map(VirtualFurnace::snapshot);
    }

    /** 在登录事件中恢复玩家全部熔炉的时间基线，并返回第一座快照。 */
    public Optional<FurnaceSnapshot> resume(UUID ownerId, long now) {
        List<VirtualFurnace> owned = ownedFurnaces(ownerId);
        for (VirtualFurnace furnace : owned) {
            synchronized (furnace) {
                if (engine.advance(furnace, now, true)) {
                    repository.save(furnace.data());
                }
            }
        }
        return owned.stream().findFirst().map(VirtualFurnace::snapshot);
    }

    /** 插件关闭前结算在线玩家，并把全部熔炉持久化为离线暂停。 */
    public void pauseAll(long now, Predicate<UUID> ownerOnline) {
        for (VirtualFurnace furnace : furnacesById.values()) {
            if (!isWritableOwner(furnace.ownerId())) {
                continue;
            }
            synchronized (furnace) {
                if (ownerOnline.test(furnace.ownerId())) {
                    engine.advance(furnace, now, true);
                }
                engine.advance(furnace, now, false);
                repository.save(furnace.data());
            }
        }
    }

    /** 将所有内存状态排入持久化队列。 */
    public void checkpoint() {
        for (VirtualFurnace furnace : furnacesById.values()) {
            if (!isWritableOwner(furnace.ownerId())) {
                continue;
            }
            synchronized (furnace) {
                repository.save(furnace.data());
            }
        }
    }

    /** 返回配置生效后的每玩家熔炉上限。 */
    public int maxFurnaces() {
        return maxFurnaces;
    }

    /** 同步保存全部数据并关闭仓库。 */
    @Override
    public void close() {
        Collection<FurnaceData> data = furnacesById.values().stream()
                .filter(furnace -> isWritableOwner(furnace.ownerId()))
                .map(VirtualFurnace::data)
                .toList();
        loadExecutor.shutdownNow();
        try {
            repository.flush(data);
        } finally {
            repository.close();
        }
    }

    /** 返回玩家第一座熔炉，不存在时创建。 */
    private synchronized VirtualFurnace firstOrCreate(UUID ownerId, long now) {
        return ownedFurnaces(ownerId).stream().findFirst().orElseGet(() -> {
            FurnaceSnapshot created = purchase(ownerId, now)
                    .orElseThrow(() -> new IllegalStateException("无法创建玩家第一座熔炉"));
            return furnacesById.get(created.furnaceId());
        });
    }

    /** 返回按玩家内序号排序的领域熔炉对象。 */
    private List<VirtualFurnace> ownedFurnaces(UUID ownerId) {
        return furnacesById.values().stream()
                .filter(furnace -> furnace.ownerId().equals(ownerId))
                .sorted(Comparator.comparingInt(VirtualFurnace::furnaceIndex))
                .toList();
    }

    /** 查找并校验指定熔炉属于给定玩家。 */
    private Optional<VirtualFurnace> owned(UUID ownerId, UUID furnaceId) {
        VirtualFurnace furnace = furnacesById.get(furnaceId);
        return furnace != null && furnace.ownerId().equals(ownerId)
                ? Optional.of(furnace)
                : Optional.empty();
    }

    /** 返回属于玩家的指定熔炉，否则拒绝越权操作。 */
    private VirtualFurnace requireOwned(UUID ownerId, UUID furnaceId) {
        return owned(ownerId, furnaceId)
                .orElseThrow(() -> new IllegalArgumentException("furnace does not belong to owner"));
    }

    /** 判断一次后台推进是否改变物品所有权或完成轮次，需要立即持久化。 */
    private boolean requiresImmediateSave(FurnaceData before, FurnaceData after) {
        return !Objects.equals(before.input(), after.input())
                || !Objects.equals(before.fuel(), after.fuel())
                || !Objects.equals(before.output(), after.output())
                || !Objects.equals(before.additionalInputs(), after.additionalInputs())
                || !Objects.equals(before.additionalFuels(), after.additionalFuels())
                || !Objects.equals(before.additionalOutputs(), after.additionalOutputs())
                || !Objects.equals(before.additionalOutputExperiences(), after.additionalOutputExperiences())
                || !Objects.equals(before.processingResult(), after.processingResult())
                || before.cycle() != after.cycle()
                || before.settledCycle() != after.settledCycle()
                || before.completedBatchCycle() != after.completedBatchCycle()
                || before.notifiedBatchCycle() != after.notifiedBatchCycle();
    }

    /** 判断新等级是否会隐藏任何仍有物品的输入、燃料或产物槽。 */
    private boolean canApplySlotLevels(VirtualFurnace furnace, FurnaceUpgradeState upgrades) {
        FurnaceData data = furnace.data();
        return emptyFrom(data.inputs(), upgrades.inputSlotLevel())
                && emptyFrom(data.fuels(), upgrades.fuelSlotLevel())
                && emptyFrom(data.outputs(), upgrades.outputSlotLevel());
    }

    /** 判断从指定等级索引开始的槽位是否全部为空。 */
    private boolean emptyFrom(List<ItemStack> items, int firstLockedIndex) {
        for (int index = firstLockedIndex; index < items.size(); index++) {
            ItemStack item = items.get(index);
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                return false;
            }
        }
        return true;
    }

    /** 确认关键快照；失败时在释放熔炉监视器前恢复操作前状态。 */
    private void persistCriticalOrRestore(VirtualFurnace furnace, FurnaceData before) {
        try {
            repository.saveCritical(furnace.data());
        } catch (RuntimeException exception) {
            furnace.restoreData(before);
            throw exception;
        }
    }

    /** 保存类型切换被拒绝前已经发生的绝对时间结算变化。 */
    private void saveRejectedTypeChangeAdvance(VirtualFurnace furnace, boolean advanced) {
        if (advanced) {
            repository.save(furnace.data());
        }
    }

    /** 表示切换熔炉类型的业务结果。 */
    public enum FurnaceTypeChange {
        SUCCESS,
        NOT_FOUND,
        NOT_EMPTY,
        SAME_TYPE
    }

    /** 表示修改升级状态的数据库和槽位安全结果。 */
    public enum UpgradeUpdate {
        SUCCESS,
        NOT_FOUND,
        LOCKED_SLOT_NOT_EMPTY
    }
}
