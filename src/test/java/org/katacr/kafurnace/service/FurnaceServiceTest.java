package org.katacr.kafurnace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceRecipeResolver;
import org.katacr.kafurnace.furnace.FurnaceRecipeSpec;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.storage.FurnaceRepository;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证领域服务的操作顺序、重启恢复和持久化边界。 */
class FurnaceServiceTest {
    /** 初始化基础 ItemStack 相似性判断所需的最小 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证取原料前会先结算到点击时刻，避免跳过刚完成的产物。 */
    @Test
    void itemMutationSettlesElapsedTimeFirst() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L);
        UUID ownerId = UUID.randomUUID();
        service.replaceInput(ownerId, new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, new ItemStack(Material.COAL), 0L);

        FurnaceSnapshot snapshot = service.replaceInput(ownerId, null, 1_000L);

        assertNull(snapshot.input());
        assertEquals(1, snapshot.output().getAmount());
        service.close();
    }

    /** 验证数据库中的运行状态在重启时不会补算未知停机区间。 */
    @Test
    void restoredRunningFurnaceRebasesAsOffline() {
        UUID ownerId = UUID.randomUUID();
        FurnaceData stored = new FurnaceData(
                UUID.randomUUID(), ownerId, FurnaceState.RUNNING,
                new ItemStack(Material.IRON_ORE), null, null, "test:iron",
                0L, 1_000L, 1_000L, 1_000L, 0L,
                0L, 0L, 1L, 0L, 0.0D
        );
        InMemoryRepository repository = new InMemoryRepository(List.of(stored));
        FurnaceService service = new FurnaceService(createEngine(), repository, 10_000L);

        service.advanceAll(50_000L, ignored -> false);
        FurnaceSnapshot paused = service.snapshot(ownerId).orElseThrow();
        assertEquals(FurnaceState.PAUSED_OFFLINE, paused.state());
        assertNull(paused.output());

        service.advanceAll(50_000L, ignored -> true);
        service.advanceAll(51_000L, ignored -> true);
        assertEquals(1, service.snapshot(ownerId).orElseThrow().output().getAmount());
        service.close();
    }

    /** 创建固定配方和燃料规则的服务层测试引擎。 */
    private FurnaceEngine createEngine() {
        FurnaceRecipeResolver recipes = input -> input != null && input.getType() == Material.IRON_ORE
                ? Optional.of(new FurnaceRecipeSpec(
                        "test:iron", new ItemStack(Material.IRON_INGOT), 1_000L, 0.5F
                ))
                : Optional.empty();
        FurnaceFuelRegistry fuels = fuel -> fuel != null && fuel.getType() == Material.COAL && fuel.getAmount() > 0
                ? Optional.of(new FuelSpec(10_000L, null))
                : Optional.empty();
        return new FurnaceEngine(recipes, fuels, 64);
    }

    /** 提供不执行 I/O 的仓库实现，用于观察服务提交的完整快照。 */
    private static final class InMemoryRepository implements FurnaceRepository {
        private final List<FurnaceData> loaded;
        private final List<FurnaceData> saved = new ArrayList<>();

        /** 创建预装指定数据库记录的内存仓库。 */
        private InMemoryRepository(List<FurnaceData> loaded) {
            this.loaded = List.copyOf(loaded);
        }

        /** 返回预装记录。 */
        @Override
        public List<FurnaceData> loadAll() {
            return loaded;
        }

        /** 记录一次异步保存请求的不可变数据。 */
        @Override
        public void save(FurnaceData data) {
            saved.add(data);
        }

        /** 记录关闭阶段提交的全部最终快照。 */
        @Override
        public void flush(Collection<FurnaceData> data) {
            saved.addAll(data);
        }

        /** 内存仓库无需释放资源。 */
        @Override
        public void close() {
        }
    }
}
