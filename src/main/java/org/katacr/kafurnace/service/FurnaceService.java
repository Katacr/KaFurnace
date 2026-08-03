package org.katacr.kafurnace.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceExtraction;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.VirtualFurnace;
import org.katacr.kafurnace.storage.FurnaceRepository;

/** 管理个人熔炉生命周期、领域事务、后台推进与持久化检查点。 */
public final class FurnaceService implements AutoCloseable {
    private final Map<UUID, VirtualFurnace> furnacesByOwner = new ConcurrentHashMap<>();
    private final FurnaceEngine engine;
    private final FurnaceRepository repository;

    /** 从仓库加载已有熔炉并创建运行服务。 */
    public FurnaceService(FurnaceEngine engine, FurnaceRepository repository) {
        this(engine, repository, System.currentTimeMillis());
    }

    /** 从仓库加载已有熔炉，并把未知停机区间重设为离线暂停。 */
    public FurnaceService(FurnaceEngine engine, FurnaceRepository repository, long loadedAt) {
        this.engine = engine;
        this.repository = repository;
        for (FurnaceData data : repository.loadAll()) {
            VirtualFurnace restored = VirtualFurnace.restore(data);
            if (engine.rebaseAsOffline(restored, loadedAt)) {
                repository.save(restored.data());
            }
            furnacesByOwner.put(data.ownerId(), restored);
        }
    }

    /** 获取玩家熔炉快照，不存在时立即创建并持久化。 */
    public FurnaceSnapshot getOrCreate(UUID ownerId, long now) {
        VirtualFurnace furnace = furnacesByOwner.computeIfAbsent(ownerId, ignored -> {
            VirtualFurnace created = VirtualFurnace.create(ownerId, now);
            repository.save(created.data());
            return created;
        });
        return furnace.snapshot();
    }

    /** 在在线玩家库存事务前结算到指定时间，并返回同一事务基线的快照。 */
    public FurnaceSnapshot settleOnline(UUID ownerId, long now) {
        VirtualFurnace furnace = require(ownerId, now);
        if (engine.advance(furnace, now, true)) {
            repository.save(furnace.data());
        }
        return furnace.snapshot();
    }

    /** 替换玩家的虚拟原料槽。 */
    public FurnaceSnapshot replaceInput(UUID ownerId, ItemStack input, long now) {
        VirtualFurnace furnace = require(ownerId, now);
        engine.advance(furnace, now, true);
        furnace.replaceInput(input, now);
        repository.save(furnace.data());
        return furnace.snapshot();
    }

    /** 替换玩家的虚拟燃料槽。 */
    public FurnaceSnapshot replaceFuel(UUID ownerId, ItemStack fuel, long now) {
        VirtualFurnace furnace = require(ownerId, now);
        engine.advance(furnace, now, true);
        furnace.replaceFuel(fuel, now);
        repository.save(furnace.data());
        return furnace.snapshot();
    }

    /** 从结果槽取出物品及对应经验。 */
    public Optional<FurnaceExtraction> extractOutput(UUID ownerId, int amount, long now) {
        VirtualFurnace furnace = require(ownerId, now);
        boolean advanced = engine.advance(furnace, now, true);
        Optional<FurnaceExtraction> extraction = furnace.extractOutput(amount, now);
        if (advanced || extraction.isPresent()) {
            repository.save(furnace.data());
        }
        return extraction;
    }

    /** 返回现有玩家熔炉快照。 */
    public Optional<FurnaceSnapshot> snapshot(UUID ownerId) {
        VirtualFurnace furnace = furnacesByOwner.get(ownerId);
        return furnace == null ? Optional.empty() : Optional.of(furnace.snapshot());
    }

    /** 推进全部熔炉并返回发生变化、需要刷新界面的快照。 */
    public List<FurnaceSnapshot> advanceAll(long now, Predicate<UUID> ownerOnline) {
        List<FurnaceSnapshot> changed = new ArrayList<>();
        for (VirtualFurnace furnace : furnacesByOwner.values()) {
            if (engine.advance(furnace, now, ownerOnline.test(furnace.ownerId()))) {
                changed.add(furnace.snapshot());
            }
        }
        return changed;
    }

    /** 在退出事件中把指定玩家熔炉推进到当前时间并暂停。 */
    public Optional<FurnaceSnapshot> pause(UUID ownerId, long now) {
        VirtualFurnace furnace = furnacesByOwner.get(ownerId);
        if (furnace == null) {
            return Optional.empty();
        }
        if (engine.advance(furnace, now, false)) {
            repository.save(furnace.data());
        }
        return Optional.of(furnace.snapshot());
    }

    /** 在登录事件中恢复指定玩家熔炉的时间基线。 */
    public Optional<FurnaceSnapshot> resume(UUID ownerId, long now) {
        VirtualFurnace furnace = furnacesByOwner.get(ownerId);
        if (furnace == null) {
            return Optional.empty();
        }
        if (engine.advance(furnace, now, true)) {
            repository.save(furnace.data());
        }
        return Optional.of(furnace.snapshot());
    }

    /** 插件关闭前结算在线玩家，并把全部已有熔炉持久化为离线暂停。 */
    public void pauseAll(long now, Predicate<UUID> ownerOnline) {
        for (VirtualFurnace furnace : furnacesByOwner.values()) {
            if (ownerOnline.test(furnace.ownerId())) {
                engine.advance(furnace, now, true);
            }
            engine.advance(furnace, now, false);
            repository.save(furnace.data());
        }
    }

    /** 将所有内存状态排入持久化队列。 */
    public void checkpoint() {
        for (VirtualFurnace furnace : furnacesByOwner.values()) {
            repository.save(furnace.data());
        }
    }

    /** 同步保存全部数据并关闭仓库。 */
    @Override
    public void close() {
        Collection<FurnaceData> data = furnacesByOwner.values().stream().map(VirtualFurnace::data).toList();
        try {
            repository.flush(data);
        } finally {
            repository.close();
        }
    }

    /** 获取玩家熔炉，不存在时按给定时间创建。 */
    private VirtualFurnace require(UUID ownerId, long now) {
        getOrCreate(ownerId, now);
        return furnacesByOwner.get(ownerId);
    }
}
