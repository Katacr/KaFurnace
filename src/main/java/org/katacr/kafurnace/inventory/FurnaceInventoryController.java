package org.katacr.kafurnace.inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FurnaceExtraction;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceRecipeResolver;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.platform.KaFurnaceScheduler;
import org.katacr.kafurnace.platform.TaskHandle;
import org.katacr.kafurnace.render.ChestFurnaceRenderer;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.storage.FurnacePersistenceException;

/** 创建箱子熔炉界面并显式执行所有受支持的虚拟槽位事务。 */
public final class FurnaceInventoryController {
    private final FurnaceService furnaces;
    private final FurnaceRecipeResolver recipes;
    private final FurnaceFuelRegistry fuels;
    private volatile ChestFurnaceRenderer renderer;
    private final MessageService messages;
    private final Logger logger;
    private final KaFurnaceScheduler scheduler;
    private final Predicate<UUID> ownerOnline;
    private final UiActionExecutor actionExecutor;
    private volatile List<Integer> inputSlots;
    private volatile List<Integer> fuelSlots;
    private volatile List<Integer> outputSlots;
    private final Map<UUID, VirtualFurnaceHolder> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, TaskHandle> guardTasks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> persistenceWarnings = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> closingSessions = ConcurrentHashMap.newKeySet();
    private volatile BiConsumer<Player, UUID> upgradeOpener;

    /** 创建连接领域服务、物品校验器和进度渲染器的库存控制器。 */
    public FurnaceInventoryController(
            FurnaceService furnaces,
            FurnaceRecipeResolver recipes,
            FurnaceFuelRegistry fuels,
            ChestFurnaceRenderer renderer,
            MessageService messages,
            Logger logger,
            KaFurnaceScheduler scheduler,
            Predicate<UUID> ownerOnline
    ) {
        this.furnaces = furnaces;
        this.recipes = recipes;
        this.fuels = fuels;
        this.renderer = renderer;
        this.messages = messages;
        this.logger = logger;
        this.scheduler = scheduler;
        this.ownerOnline = ownerOnline;
        this.actionExecutor = new UiActionExecutor(scheduler);
        this.inputSlots = renderer.inputSlots();
        this.fuelSlots = renderer.fuelSlots();
        this.outputSlots = renderer.outputSlots();
    }

    /** 注册详细熔炉等级按钮使用的升级菜单打开回调。 */
    public void setUpgradeOpener(BiConsumer<Player, UUID> upgradeOpener) {
        this.upgradeOpener = java.util.Objects.requireNonNull(upgradeOpener, "upgradeOpener");
    }

    /** 为玩家打开或重新创建其个人可配置箱子熔炉视图。 */
    public void open(Player player) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(player.getUniqueId(), now);
        open(player, snapshot);
    }

    /** 按 ID 打开属于玩家的指定虚拟熔炉。 */
    public void open(Player player, UUID furnaceId) {
        open(player, player.getUniqueId(), furnaceId);
    }

    /** 按指定所有者和查看者打开虚拟熔炉，供管理员代开使用。 */
    public void open(Player viewer, UUID ownerId, UUID furnaceId) {
        FurnaceSnapshot snapshot = furnaces.settle(
                ownerId, furnaceId, System.currentTimeMillis(), ownerOnline.test(ownerId)
        );
        open(viewer, snapshot);
    }

    /** 使用同一权威快照创建并打开箱子熔炉视图。 */
    private void open(Player player, FurnaceSnapshot snapshot) {
        cancelGuard(player.getUniqueId());
        closingSessions.remove(player.getUniqueId());
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(
                player.getUniqueId(), snapshot.ownerId(), snapshot.furnaceId()
        );
        Inventory inventory = Bukkit.createInventory(
                holder,
                renderer.inventorySize(),
                renderer.title(player, snapshot)
        );
        holder.attach(inventory);
        sessions.put(player.getUniqueId(), holder);
        renderer.initialize(player, inventory);
        renderer.render(player, inventory, snapshot);
        recordRendered(holder, snapshot);
        player.openInventory(inventory);
        startGuard(player, holder);
    }

    /** 关闭现有视图并切换到重载后经过校验的新熔炉布局。 */
    public void reloadRenderer(ChestFurnaceRenderer newRenderer) {
        closeAll();
        renderer = newRenderer;
        inputSlots = newRenderer.inputSlots();
        fuelSlots = newRenderer.fuelSlots();
        outputSlots = newRenderer.outputSlots();
    }

    /** 处理一次库存点击；返回 true 表示属于 KaFurnace 视图。 */
    public boolean handleClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        Optional<VirtualFurnaceHolder> optionalHolder = resolveHolder(
                event.getView().getTopInventory(),
                player.getUniqueId(),
                sessions
        );
        if (optionalHolder.isEmpty()) {
            return false;
        }
        VirtualFurnaceHolder holder = optionalHolder.get();
        if (closingSessions.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return true;
        }
        if (!holder.viewerId().equals(player.getUniqueId())) {
            event.setCancelled(true);
            return true;
        }
        if (reconcileTop(player, holder, event.getView().getTopInventory())) {
            event.setCancelled(true);
            return true;
        }

        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlot() < 0) {
            return true;
        }
        if (event.getRawSlot() >= topSize) {
            if (event.isShiftClick()) {
                event.setCancelled(true);
                shiftFromPlayer(event, player, holder);
            } else if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
                event.setCancelled(true);
            }
            return true;
        }

        event.setCancelled(true);
        if (event.isShiftClick()) {
            shiftFromVirtual(player, holder, event.getRawSlot());
            return true;
        }
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
            return true;
        }
        FurnaceSnapshot snapshot = furnaces.snapshot(holder.ownerId(), holder.furnaceId()).orElse(null);
        if (snapshot == null) {
            return true;
        }
        if (renderer.isLevelSlot(event.getRawSlot())
                && holder.ownerId().equals(player.getUniqueId())) {
            BiConsumer<Player, UUID> opener = upgradeOpener;
            if (opener != null) {
                opener.accept(player, holder.furnaceId());
            }
            return true;
        }
        List<String> actions = renderer.actions(
                player,
                event.getRawSlot(),
                event.isRightClick(),
                snapshot
        );
        if (!actions.isEmpty()) {
            actionExecutor.execute(player, actions);
            return true;
        }
        StorageSlot storage = storageSlot(event.getRawSlot(), snapshot);
        if (storage == null) {
            return true;
        }
        if (storage.kind() == StorageKind.OUTPUT) {
            takeOutputToCursor(player, holder, storage.index(), event.isRightClick());
        } else {
            interactStorageSlot(player, holder, storage, event.isRightClick());
        }
        return true;
    }

    /** 取消任何触及虚拟顶部库存的拖拽事务。 */
    public boolean handleDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        Optional<VirtualFurnaceHolder> optionalHolder = resolveHolder(
                event.getView().getTopInventory(),
                player.getUniqueId(),
                sessions
        );
        if (optionalHolder.isEmpty()) {
            return false;
        }
        VirtualFurnaceHolder holder = optionalHolder.get();
        if (closingSessions.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return true;
        }
        if (!holder.viewerId().equals(player.getUniqueId())
                || reconcileTop(player, holder, event.getView().getTopInventory())) {
            event.setCancelled(true);
            return true;
        }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) {
            event.setCancelled(true);
        }
        return true;
    }

    /** 在界面关闭后移除会话引用，物品本身始终保存在领域状态。 */
    public void handleClose(Player player, Inventory inventory) {
        resolveHolder(inventory, player.getUniqueId(), sessions).ifPresent(holder -> {
            if (!closingSessions.remove(player.getUniqueId())) {
                reconcileTop(player, holder, inventory);
            }
            sessions.remove(player.getUniqueId(), holder);
            cancelGuard(player.getUniqueId());
            try {
                furnaces.persistOwner(holder.ownerId());
            } catch (RuntimeException exception) {
                logger.warning("关闭 KaFurnace 界面时提交写回失败 owner=" + holder.ownerId()
                        + ": " + exception.getMessage());
            }
        });
    }

    /** 用最新快照刷新打开中的槽位与进度。 */
    public void refresh(FurnaceSnapshot snapshot) {
        for (Map.Entry<UUID, VirtualFurnaceHolder> entry : List.copyOf(sessions.entrySet())) {
            UUID viewerId = entry.getKey();
            VirtualFurnaceHolder holder = entry.getValue();
            if (closingSessions.contains(viewerId)
                    || !holder.ownerId().equals(snapshot.ownerId())
                    || !holder.furnaceId().equals(snapshot.furnaceId())
                    || holder.isOlderThanRendered(snapshot)) {
                continue;
            }
            scheduler.runPlayer(viewerId, player -> renderSnapshot(player, holder, snapshot),
                    () -> cleanupSession(viewerId, holder));
        }
    }

    /** 在查看者所属调度线程渲染后台推进后的快照。 */
    private void renderSnapshot(Player player, VirtualFurnaceHolder holder, FurnaceSnapshot snapshot) {
        if (closingSessions.contains(player.getUniqueId())
                || sessions.get(player.getUniqueId()) != holder
                || holder.isOlderThanRendered(snapshot)) {
            return;
        }
        renderer.render(player, holder.getInventory(), snapshot);
        if (isCurrentView(
                player.getOpenInventory().getTopInventory(),
                player.getUniqueId(),
                holder,
                sessions
        )) {
            renderer.render(player, player.getOpenInventory().getTopInventory(), snapshot);
        }
        recordRendered(holder, snapshot);
    }

    /** 在玩家实体线程配送已解锁熔炉产物，并认领一次性完成通知。 */
    public void processOnlineAbilities(Player player) {
        UUID ownerId = player.getUniqueId();
        for (FurnaceSnapshot initial : furnaces.list(ownerId)) {
            FurnaceSnapshot current = initial;
            if (current.upgrades().autoOutputDeliveryEnabled()) {
                current = deliverAutoOutput(player, current);
            }
            if (current.upgrades().completionNotificationEnabled()) {
                furnaces.claimCompletionNotification(
                        ownerId, current.furnaceId(), System.currentTimeMillis()
                ).ifPresent(claimed -> player.sendMessage(messages.colored(
                        "command.completion-notification",
                        "index", Integer.toString(claimed.furnaceIndex())
                )));
            }
        }
    }

    /** 尽量把一座熔炉各输出槽送入背包，放不下的物品继续保留在虚拟槽。 */
    private FurnaceSnapshot deliverAutoOutput(Player player, FurnaceSnapshot snapshot) {
        FurnaceSnapshot current = snapshot;
        for (int index = 0; index < current.upgrades().outputSlotLevel(); index++) {
            ItemStack output = current.outputs().get(index);
            int amount = Math.min(capacity(player.getInventory(), output), empty(output) ? 0 : output.getAmount());
            if (amount <= 0) {
                continue;
            }
            try {
                Optional<FurnaceExtraction> extraction = furnaces.extractOutput(
                        current.ownerId(), current.furnaceId(), index, amount, System.currentTimeMillis()
                );
                if (extraction.isEmpty()) {
                    continue;
                }
                returnToPlayer(player, List.of(extraction.get().item()));
                grantExperience(player, extraction.get().experience());
                current = furnaces.snapshot(current.ownerId(), current.furnaceId()).orElse(current);
                refresh(current);
            } catch (FurnacePersistenceException exception) {
                VirtualFurnaceHolder holder = sessions.get(player.getUniqueId());
                if (holder != null && holder.furnaceId().equals(current.furnaceId())) {
                    handlePersistenceFailure(player, holder, exception);
                } else {
                    logger.warning("自动配送产物时数据库拒绝 player=" + player.getUniqueId()
                            + " furnace=" + current.furnaceId() + ": " + exception.getMessage());
                }
                break;
            }
        }
        return current;
    }

    /** 关闭插件持有的全部打开视图。 */
    public void closeAll() {
        for (Map.Entry<UUID, VirtualFurnaceHolder> entry : List.copyOf(sessions.entrySet())) {
            UUID playerId = entry.getKey();
            VirtualFurnaceHolder holder = entry.getValue();
            closingSessions.add(playerId);
            cancelGuard(playerId);
            scheduler.runPlayer(playerId, player -> {
                Inventory top = player.getOpenInventory().getTopInventory();
                if (isCurrentView(top, playerId, holder, sessions)) {
                    player.closeInventory();
                }
                cleanupSession(playerId, holder);
            }, () -> cleanupSession(playerId, holder));
        }
    }

    /** Folia 停用阶段只丢弃会话引用，不为已禁用插件注册新的实体任务。 */
    public void discardAllForDisable() {
        for (UUID playerId : List.copyOf(sessions.keySet())) {
            cancelGuard(playerId);
        }
        sessions.clear();
        closingSessions.clear();
        guardTasks.clear();
        persistenceWarnings.clear();
    }

    /** 在玩家实体线程为当前详细熔炉视图启动每 Tick 守恒校验。 */
    private void startGuard(Player player, VirtualFurnaceHolder holder) {
        TaskHandle task = scheduler.runPlayerTimer(
                player,
                1L,
                1L,
                () -> guardOpenView(player, holder),
                () -> cleanupSession(player.getUniqueId(), holder)
        );
        guardTasks.put(player.getUniqueId(), task);
    }

    /** 校验单名玩家当前详细熔炉视图的显示物品守恒。 */
    private void guardOpenView(Player player, VirtualFurnaceHolder holder) {
        UUID playerId = player.getUniqueId();
        if (closingSessions.contains(playerId)) {
            return;
        }
        Inventory top = player.getOpenInventory().getTopInventory();
        if (isCurrentView(top, playerId, holder, sessions)) {
            reconcileTop(player, holder, top);
        } else {
            cleanupSession(playerId, holder);
        }
    }

    /** 取消指定玩家当前的守恒周期任务。 */
    private void cancelGuard(UUID playerId) {
        TaskHandle task = guardTasks.remove(playerId);
        if (task != null) {
            task.cancel();
        }
    }

    /** 只在 holder 仍为当前会话时清理引用和守恒任务。 */
    private void cleanupSession(UUID playerId, VirtualFurnaceHolder holder) {
        if (sessions.remove(playerId, holder)) {
            closingSessions.remove(playerId);
            cancelGuard(playerId);
        }
    }

    /** 使用所有者实时在线状态结算管理员或本人正在查看的熔炉。 */
    private FurnaceSnapshot settle(VirtualFurnaceHolder holder, long now) {
        return furnaces.settle(
                holder.ownerId(), holder.furnaceId(), now, ownerOnline.test(holder.ownerId())
        );
    }

    /** 重放原料或燃料顶部槽位与玩家光标之间的普通点击。 */
    private void interactStorageSlot(
            Player player,
            VirtualFurnaceHolder holder,
            StorageSlot storage,
            boolean rightClick
    ) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = settle(holder, now);
        ItemStack current = storage.kind() == StorageKind.INPUT
                ? snapshot.inputs().get(storage.index())
                : snapshot.fuels().get(storage.index());
        InventoryTransfer.Result result = InventoryTransfer.interact(
                current,
                player.getItemOnCursor(),
                rightClick,
                item -> storage.kind() == StorageKind.INPUT
                        ? recipes.resolve(snapshot.type(), item).isPresent()
                        : fuels.resolve(item).isPresent()
        );
        if (!result.changed()) {
            return;
        }
        ItemStack originalCursor = copy(player.getItemOnCursor());
        player.setItemOnCursor(result.cursor());
        try {
            FurnaceSnapshot updated = storage.kind() == StorageKind.INPUT
                    ? furnaces.replaceInput(
                            holder.ownerId(), holder.furnaceId(), storage.index(), result.slot(), now,
                            ownerOnline.test(holder.ownerId())
                    )
                    : furnaces.replaceFuel(
                            holder.ownerId(), holder.furnaceId(), storage.index(), result.slot(), now,
                            ownerOnline.test(holder.ownerId())
                    );
            refresh(updated);
        } catch (FurnacePersistenceException exception) {
            player.setItemOnCursor(originalCursor);
            handlePersistenceFailure(player, holder, exception);
        }
    }

    /** 把玩家背包中的受支持物品 Shift 合并到对应虚拟槽位。 */
    private void shiftFromPlayer(InventoryClickEvent event, Player player, VirtualFurnaceHolder holder) {
        long now = System.currentTimeMillis();
        ItemStack moving = copy(event.getCurrentItem());
        if (empty(moving)) {
            return;
        }
        FurnaceSnapshot snapshot = settle(holder, now);
        StorageSlot target;
        if (fuels.resolve(moving).isPresent()) {
            int index = acceptingStorageIndex(
                    snapshot.fuels(), snapshot.upgrades().fuelSlotLevel(), moving
            );
            target = index < 0 ? null : new StorageSlot(StorageKind.FUEL, index);
        } else if (recipes.resolve(snapshot.type(), moving).isPresent()) {
            int index = acceptingStorageIndex(
                    snapshot.inputs(), snapshot.upgrades().inputSlotLevel(), moving
            );
            target = index < 0 ? null : new StorageSlot(StorageKind.INPUT, index);
        } else {
            return;
        }
        if (target == null) {
            return;
        }
        ItemStack targetItem = target.kind() == StorageKind.INPUT
                ? snapshot.inputs().get(target.index())
                : snapshot.fuels().get(target.index());
        InventoryTransfer.Result result = InventoryTransfer.interact(targetItem, moving, false, ignored -> true);
        if (!result.changed()) {
            return;
        }
        event.setCurrentItem(result.cursor());
        try {
            FurnaceSnapshot updated = target.kind() == StorageKind.INPUT
                    ? furnaces.replaceInput(
                            holder.ownerId(), holder.furnaceId(), target.index(), result.slot(), now,
                            ownerOnline.test(holder.ownerId())
                    )
                    : furnaces.replaceFuel(
                            holder.ownerId(), holder.furnaceId(), target.index(), result.slot(), now,
                            ownerOnline.test(holder.ownerId())
                    );
            refresh(updated);
        } catch (FurnacePersistenceException exception) {
            event.setCurrentItem(moving);
            handlePersistenceFailure(player, holder, exception);
        }
    }

    /** 把虚拟顶部槽位物品按背包容量 Shift 转移给玩家。 */
    private void shiftFromVirtual(Player player, VirtualFurnaceHolder holder, int slot) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = settle(holder, now);
        StorageSlot storage = storageSlot(slot, snapshot);
        if (storage == null) {
            return;
        }
        if (storage.kind() == StorageKind.OUTPUT) {
            ItemStack output = snapshot.outputs().get(storage.index());
            int capacity = capacity(player.getInventory(), output);
            takeOutputToInventory(player, holder, storage.index(), capacity);
            return;
        }
        ItemStack moving = storage.kind() == StorageKind.INPUT
                ? snapshot.inputs().get(storage.index())
                : snapshot.fuels().get(storage.index());
        if (empty(moving)) {
            return;
        }
        int capacity = capacity(player.getInventory(), moving);
        int moved = Math.min(capacity, moving.getAmount());
        if (moved <= 0) {
            return;
        }
        ItemStack transferred = moving.clone();
        transferred.setAmount(moved);
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(transferred);
        int delivered = moved - leftovers.values().stream().mapToInt(ItemStack::getAmount).sum();
        if (delivered <= 0) {
            return;
        }
        transferred.setAmount(delivered);
        moving.setAmount(moving.getAmount() - delivered);
        try {
            FurnaceSnapshot updated = storage.kind() == StorageKind.INPUT
                    ? furnaces.replaceInput(
                            holder.ownerId(), holder.furnaceId(), storage.index(), copy(moving), now,
                            ownerOnline.test(holder.ownerId())
                    )
                    : furnaces.replaceFuel(
                            holder.ownerId(), holder.furnaceId(), storage.index(), copy(moving), now,
                            ownerOnline.test(holder.ownerId())
                    );
            refresh(updated);
        } catch (FurnacePersistenceException exception) {
            List<ItemStack> unresolved = removeFromPlayer(player, List.of(transferred));
            if (!unresolved.isEmpty()) {
                logger.severe(messages.get(
                        "plugin.inventory-conservation-failed",
                        "player", player.getUniqueId().toString(),
                        "amount", Integer.toString(unresolved.stream().mapToInt(ItemStack::getAmount).sum())
                ));
            }
            handlePersistenceFailure(player, holder, exception);
        }
    }

    /** 将可提取产物放入相容光标，并同步结算对应经验。 */
    private void takeOutputToCursor(
            Player player,
            VirtualFurnaceHolder holder,
            int outputIndex,
            boolean rightClick
    ) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = settle(holder, now);
        ItemStack output = snapshot.outputs().get(outputIndex);
        ItemStack cursor = copy(player.getItemOnCursor());
        if (empty(output) || (!empty(cursor) && !cursor.isSimilar(output))) {
            return;
        }
        int cursorAmount = empty(cursor) ? 0 : cursor.getAmount();
        int capacity = output.getMaxStackSize() - cursorAmount;
        int requested = rightClick ? (output.getAmount() + 1) / 2 : output.getAmount();
        int amount = Math.min(capacity, requested);
        Optional<FurnaceExtraction> extraction;
        try {
            extraction = furnaces.extractOutput(
                    holder.ownerId(), holder.furnaceId(), outputIndex, amount, now,
                    ownerOnline.test(holder.ownerId())
            );
        } catch (FurnacePersistenceException exception) {
            handlePersistenceFailure(player, holder, exception);
            return;
        }
        if (extraction.isEmpty()) {
            return;
        }
        ItemStack taken = extraction.get().item();
        if (empty(cursor)) {
            cursor = taken;
        } else {
            cursor.setAmount(cursor.getAmount() + taken.getAmount());
        }
        player.setItemOnCursor(cursor);
        grantExperience(player, extraction.get().experience());
        furnaces.snapshot(holder.ownerId(), holder.furnaceId()).ifPresent(this::refresh);
    }

    /** 按已计算容量将产物转入玩家背包并结算经验。 */
    private void takeOutputToInventory(
            Player player,
            VirtualFurnaceHolder holder,
            int outputIndex,
            int capacity
    ) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = settle(holder, now);
        ItemStack output = snapshot.outputs().get(outputIndex);
        if (empty(output) || capacity <= 0) {
            return;
        }
        int amount = Math.min(capacity, output.getAmount());
        try {
            furnaces.extractOutput(
                    holder.ownerId(), holder.furnaceId(), outputIndex, amount, now,
                    ownerOnline.test(holder.ownerId())
            ).ifPresent(extraction -> {
                returnToPlayer(player, List.of(extraction.item()));
                grantExperience(player, extraction.experience());
                furnaces.snapshot(holder.ownerId(), holder.furnaceId()).ifPresent(this::refresh);
            });
        } catch (FurnacePersistenceException exception) {
            handlePersistenceFailure(player, holder, exception);
        }
    }

    /** 使用原版概率舍入方式把小数经验转换成玩家经验点。 */
    private void grantExperience(Player player, double experience) {
        int points = (int) Math.floor(experience);
        double fraction = experience - points;
        if (fraction > 0.0D && ThreadLocalRandom.current().nextDouble() < fraction) {
            points++;
        }
        if (points > 0) {
            player.giveExp(points);
        }
    }

    /** 计算玩家存储槽位可接收指定同类物品的总数量。 */
    private int capacity(Inventory inventory, ItemStack item) {
        if (empty(item)) {
            return 0;
        }
        int capacity = 0;
        for (ItemStack existing : inventory.getStorageContents()) {
            if (empty(existing)) {
                capacity += item.getMaxStackSize();
            } else if (existing.isSimilar(item)) {
                capacity += Math.max(0, existing.getMaxStackSize() - existing.getAmount());
            }
        }
        return capacity;
    }

    /**
     * 对比箱子中的虚拟物品槽与权威快照，并逆向补偿未经授权的背包搬运。
     * 返回 true 表示发现并修复了未授权改动，调用方应取消当前库存事件。
     */
    private boolean reconcileTop(Player player, VirtualFurnaceHolder holder, Inventory top) {
        FurnaceSnapshot current = furnaces.snapshot(holder.ownerId(), holder.furnaceId()).orElse(null);
        if (current == null) {
            return false;
        }
        ItemStack[] expected = holder.renderedStorage();
        if (expected == null) {
            expected = storageItems(current);
            recordRendered(holder, current);
        }
        ItemStack[] actual = storageItems(top, current);
        InventoryReconciliation.Compensation compensation = InventoryReconciliation.compare(expected, actual);
        if (compensation.isEmpty()) {
            return false;
        }

        List<ItemStack> unresolved = removeFromPlayer(player, compensation.removeFromPlayer());
        for (ItemStack missing : unresolved) {
            int forfeited;
            try {
                forfeited = furnaces.forfeitDisplayedItem(
                        holder.ownerId(),
                        holder.furnaceId(),
                        missing,
                        missing.getAmount(),
                        System.currentTimeMillis()
                );
            } catch (FurnacePersistenceException exception) {
                handlePersistenceFailure(player, holder, exception);
                forfeited = 0;
            }
            if (forfeited < missing.getAmount()) {
                logger.severe(messages.get(
                        "plugin.inventory-conservation-failed",
                        "player", player.getUniqueId().toString(),
                        "amount", Integer.toString(missing.getAmount() - forfeited)
                ));
            }
        }

        FurnaceSnapshot repaired = furnaces.snapshot(holder.ownerId(), holder.furnaceId()).orElse(current);
        renderer.render(player, top, repaired);
        recordRendered(holder, repaired);
        returnToPlayer(player, compensation.returnToPlayer());
        player.updateInventory();
        return true;
    }

    /** 从玩家存储槽和光标收回未经授权移出的虚拟显示副本，并返回未收回部分。 */
    private List<ItemStack> removeFromPlayer(Player player, List<ItemStack> requested) {
        ItemStack[] storage = player.getInventory().getStorageContents();
        ItemStack cursor = copy(player.getItemOnCursor());
        List<ItemStack> unresolved = new ArrayList<>();
        for (ItemStack request : requested) {
            int remaining = request.getAmount();
            for (int slot = 0; slot < storage.length && remaining > 0; slot++) {
                ItemStack existing = storage[slot];
                if (empty(existing) || !existing.isSimilar(request)) {
                    continue;
                }
                int removed = Math.min(remaining, existing.getAmount());
                existing.setAmount(existing.getAmount() - removed);
                storage[slot] = copy(existing);
                remaining -= removed;
            }
            if (remaining > 0 && !empty(cursor) && cursor.isSimilar(request)) {
                int removed = Math.min(remaining, cursor.getAmount());
                cursor.setAmount(cursor.getAmount() - removed);
                cursor = copy(cursor);
                remaining -= removed;
            }
            if (remaining > 0) {
                ItemStack missing = request.clone();
                missing.setAmount(remaining);
                unresolved.add(missing);
            }
        }
        player.getInventory().setStorageContents(storage);
        player.setItemOnCursor(cursor);
        return unresolved;
    }

    /** 把未经虚拟事务从玩家背包搬入顶部槽的物品完整返还给玩家。 */
    private void returnToPlayer(Player player, List<ItemStack> returned) {
        for (ItemStack item : returned) {
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item);
            for (ItemStack leftover : leftovers.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
                logger.warning(messages.get(
                        "plugin.inventory-return-dropped",
                        "player", player.getUniqueId().toString(),
                        "amount", Integer.toString(leftover.getAmount())
                ));
            }
        }
    }

    /** 向玩家限频报告数据库拒绝，并重新渲染已经由服务层回滚的权威状态。 */
    private void handlePersistenceFailure(
            Player player,
            VirtualFurnaceHolder holder,
            FurnacePersistenceException exception
    ) {
        long now = System.currentTimeMillis();
        Long previous = persistenceWarnings.put(player.getUniqueId(), now);
        if (previous == null || now - previous >= 5_000L) {
            player.sendMessage(messages.colored("command.persistence-failed"));
            logger.warning("拒绝未持久化的虚拟熔炉物品事务 player="
                    + player.getUniqueId() + ": " + exception.getMessage());
        }
        furnaces.snapshot(holder.ownerId(), holder.furnaceId()).ifPresent(this::refresh);
    }

    /** 将一个顶部原始槽映射为当前等级已解锁的逻辑存储槽。 */
    private StorageSlot storageSlot(int rawSlot, FurnaceSnapshot snapshot) {
        int inputIndex = inputSlots.indexOf(rawSlot);
        if (inputIndex >= 0 && inputIndex < snapshot.upgrades().inputSlotLevel()) {
            return new StorageSlot(StorageKind.INPUT, inputIndex);
        }
        int fuelIndex = fuelSlots.indexOf(rawSlot);
        if (fuelIndex >= 0 && fuelIndex < snapshot.upgrades().fuelSlotLevel()) {
            return new StorageSlot(StorageKind.FUEL, fuelIndex);
        }
        int outputIndex = outputSlots.indexOf(rawSlot);
        if (outputIndex >= 0 && outputIndex < snapshot.upgrades().outputSlotLevel()) {
            return new StorageSlot(StorageKind.OUTPUT, outputIndex);
        }
        return null;
    }

    /** 优先返回可合并同类物品的槽位，其次返回第一个空的已解锁槽位。 */
    private int acceptingStorageIndex(List<ItemStack> items, int unlocked, ItemStack moving) {
        int emptyIndex = -1;
        for (int index = 0; index < unlocked; index++) {
            ItemStack item = items.get(index);
            if (empty(item)) {
                if (emptyIndex < 0) {
                    emptyIndex = index;
                }
            } else if (item.isSimilar(moving) && item.getAmount() < item.getMaxStackSize()) {
                return index;
            }
        }
        return emptyIndex;
    }

    /** 返回快照中按原料、燃料、产物顺序排列的全部已解锁物品。 */
    private ItemStack[] storageItems(FurnaceSnapshot snapshot) {
        List<ItemStack> items = new ArrayList<>();
        items.addAll(snapshot.inputs().subList(0, visibleInputs(snapshot)));
        items.addAll(snapshot.fuels().subList(0, visibleFuels(snapshot)));
        items.addAll(snapshot.outputs().subList(0, visibleOutputs(snapshot)));
        return items.toArray(ItemStack[]::new);
    }

    /** 从顶部库存读取与快照等级相同顺序的全部已解锁物理槽。 */
    private ItemStack[] storageItems(Inventory inventory, FurnaceSnapshot snapshot) {
        List<ItemStack> items = new ArrayList<>();
        for (int index = 0; index < visibleInputs(snapshot); index++) {
            items.add(inventory.getItem(inputSlots.get(index)));
        }
        for (int index = 0; index < visibleFuels(snapshot); index++) {
            items.add(inventory.getItem(fuelSlots.get(index)));
        }
        for (int index = 0; index < visibleOutputs(snapshot); index++) {
            items.add(inventory.getItem(outputSlots.get(index)));
        }
        return items.toArray(ItemStack[]::new);
    }

    /** 按当前布局数量记录守恒快照。 */
    private void recordRendered(VirtualFurnaceHolder holder, FurnaceSnapshot snapshot) {
        holder.recordRendered(
                snapshot,
                visibleInputs(snapshot),
                visibleFuels(snapshot),
                visibleOutputs(snapshot)
        );
    }

    /** 返回当前布局实际可见的已解锁原料槽数。 */
    private int visibleInputs(FurnaceSnapshot snapshot) {
        return Math.min(inputSlots.size(), snapshot.upgrades().inputSlotLevel());
    }

    /** 返回当前布局实际可见的已解锁燃料槽数。 */
    private int visibleFuels(FurnaceSnapshot snapshot) {
        return Math.min(fuelSlots.size(), snapshot.upgrades().fuelSlotLevel());
    }

    /** 返回当前布局实际可见的已解锁产物槽数。 */
    private int visibleOutputs(FurnaceSnapshot snapshot) {
        return Math.min(outputSlots.size(), snapshot.upgrades().outputSlotLevel());
    }

    /**
     * 识别一个顶部库存是否属于玩家当前的 KaFurnace 会话。
     *
     * <p>部分服务端实现或库存插件会包装顶部库存，导致自定义 holder 无法从事件中取回；
     * 此时使用打开界面时登记的库存实例作为兼容回退。</p>
     */
    static Optional<VirtualFurnaceHolder> resolveHolder(
            Inventory inventory,
            UUID playerId,
            Map<UUID, VirtualFurnaceHolder> sessions
    ) {
        VirtualFurnaceHolder active = sessions.get(playerId);
        if (active != null && sameInventory(active.getInventory(), inventory)) {
            return Optional.of(active);
        }
        InventoryHolder nativeHolder = inventory.getHolder();
        return nativeHolder instanceof VirtualFurnaceHolder virtual
                && virtual.viewerId().equals(playerId)
                ? Optional.of(virtual)
                : Optional.empty();
    }

    /** 判断玩家当前顶部库存是否仍指向预期的虚拟熔炉会话。 */
    static boolean isCurrentView(
            Inventory inventory,
            UUID playerId,
            VirtualFurnaceHolder expected,
            Map<UUID, VirtualFurnaceHolder> sessions
    ) {
        return resolveHolder(inventory, playerId, sessions)
                .filter(holder -> holder == expected)
                .isPresent();
    }

    /** 判断事件库存是否就是打开界面时登记的同一个 Bukkit 库存。 */
    private static boolean sameInventory(Inventory expected, Inventory actual) {
        return expected == actual || (expected != null && expected.equals(actual));
    }

    /** 判断 Bukkit 物品是否为空引用、空气或零数量。 */
    private boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** 返回用于事务计算的物品副本，空物品统一使用 null。 */
    private ItemStack copy(ItemStack item) {
        return empty(item) ? null : item.clone();
    }

    /** 区分顶部库存中的三类权威虚拟槽。 */
    private enum StorageKind {
        INPUT,
        FUEL,
        OUTPUT
    }

    /** 保存一次物理槽映射后的类别和零基逻辑索引。 */
    private record StorageSlot(StorageKind kind, int index) {
    }
}
