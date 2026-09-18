package org.katacr.kafurnace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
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
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.storage.FurnacePersistenceException;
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

    /** 验证通过服务层中途取空原料会立即清零旧配方进度。 */
    @Test
    void removingInputImmediatelyCancelsProgress() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L);
        UUID ownerId = UUID.randomUUID();
        service.replaceInput(ownerId, new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, new ItemStack(Material.COAL), 0L);
        service.advanceAll(400L, ignored -> true);

        FurnaceSnapshot snapshot = service.replaceInput(ownerId, null, 400L);

        assertNull(snapshot.input());
        assertNull(snapshot.output());
        assertEquals(0.0D, snapshot.cookProgress(), 0.000_001D);
        service.close();
    }

    /** 验证数据库中的运行状态在重启时不会补算未知停机区间。 */
    @Test
    void restoredRunningFurnaceRebasesAsOffline() {
        UUID ownerId = UUID.randomUUID();
        FurnaceData stored = new FurnaceData(
                UUID.randomUUID(), ownerId, FurnaceState.RUNNING,
                new ItemStack(Material.IRON_ORE), null, null,
                new ItemStack(Material.IRON_INGOT), "test:iron",
                0L, 1_000L, 1_000L, 1_000L, 0L,
                0L, 0L, 1L, 0L, 0.5D, 0.0D,
                FurnaceType.FURNACE, 1, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
        InMemoryRepository repository = new InMemoryRepository(List.of(stored));
        FurnaceService service = new FurnaceService(createEngine(), repository, 10_000L);

        service.advanceAll(50_000L, ignored -> false);
        FurnaceSnapshot paused = service.snapshot(ownerId).orElseThrow();
        assertEquals(FurnaceState.PAUSED_OFFLINE, paused.state());
        assertEquals(Material.IRON_ORE, paused.input().getType());
        assertNull(paused.output());

        service.advanceAll(50_000L, ignored -> true);
        service.advanceAll(51_000L, ignored -> true);
        assertEquals(1, service.snapshot(ownerId).orElseThrow().output().getAmount());
        service.close();
    }

    /** 验证跨服模式启动不预加载，登录时按需加载，退出时阻塞写回并释放。 */
    @Test
    void crossServerLoadsOnDemandAndReleasesAfterWrite() {
        UUID ownerId = UUID.randomUUID();
        FurnaceData stored = idleFurnace(ownerId, UUID.randomUUID());
        InMemoryRepository repository = new InMemoryRepository(List.of(stored));
        FurnaceService service = new FurnaceService(
                createEngine(), repository, 0L, FurnaceService.ABSOLUTE_MAX_FURNACES, true
        );

        assertTrue(service.isCrossServer());
        assertEquals(0, repository.loadAllCalls);
        service.loadOwner(ownerId, 0L, true);
        assertEquals(1, service.list(ownerId).size());

        int beforeRelease = repository.saved.size();
        service.releaseOwner(ownerId, 0L);
        assertTrue(repository.saved.size() > beforeRelease);

        int afterRelease = repository.saved.size();
        service.releaseOwner(ownerId, 0L);
        assertEquals(afterRelease, repository.saved.size());
        service.close();
    }

    /** 创建一个空闲状态的最小持久化数据副本。 */
    private FurnaceData idleFurnace(UUID ownerId, UUID furnaceId) {
        return new FurnaceData(
                furnaceId, ownerId, FurnaceState.IDLE,
                null, null, null, null, null,
                0L, 0L, 0L, 0L, 0L,
                0L, 0L, 1L, 0L, 0.0D, 0.0D,
                FurnaceType.FURNACE, 1, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }

    /** 验证后台点燃燃料时立即保存，但原料在完成前保持可见且不扣除。 */
    @Test
    void backgroundStartPersistsFuelWithoutDeductingInput() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L);
        UUID ownerId = UUID.randomUUID();
        service.replaceInput(ownerId, new ItemStack(Material.IRON_ORE, 2), 0L);
        service.replaceFuel(ownerId, new ItemStack(Material.COAL), 0L);
        int savesBeforeAdvance = repository.saved.size();

        service.advanceAll(1L, ignored -> true);

        assertTrue(repository.saved.size() > savesBeforeAdvance);
        FurnaceData saved = repository.saved.get(repository.saved.size() - 1);
        assertEquals(2, saved.input().getAmount());
        assertNull(saved.fuel());
        service.close();
    }

    /** 验证同一玩家可持有十座独立熔炉，精确 ID 操作不会串槽。 */
    @Test
    void supportsTenIndependentFurnacesPerOwner() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot first = service.getOrCreate(ownerId, 0L);
        FurnaceSnapshot second = service.purchase(ownerId, 0L).orElseThrow();
        for (int index = 3; index <= 10; index++) {
            service.purchase(ownerId, 0L).orElseThrow();
        }

        service.replaceInput(ownerId, second.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);

        assertEquals(10, service.list(ownerId).size());
        assertTrue(service.purchase(ownerId, 0L).isEmpty());
        assertNull(service.snapshot(ownerId, first.furnaceId()).orElseThrow().input());
        assertEquals(
                Material.IRON_ORE,
                service.snapshot(ownerId, second.furnaceId()).orElseThrow().input().getType()
        );
        service.close();
    }

    /** 验证初始熔炉只会补足到目标数量，配置为零时不会创建且不会删除已有熔炉。 */
    @Test
    void ensuresConfiguredInitialFurnaceCountWithoutRemovingOwnedFurnaces() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();

        assertTrue(service.ensureInitialFurnaces(ownerId, 0, 0L).isEmpty());
        assertEquals(3, service.ensureInitialFurnaces(ownerId, 3, 1L).size());
        assertEquals(3, service.ensureInitialFurnaces(ownerId, 1, 2L).size());
        assertEquals(List.of(1, 2, 3), service.list(ownerId).stream()
                .map(FurnaceSnapshot::furnaceIndex)
                .toList());
        service.close();
    }

    /** 验证只有完全空置的熔炉才能切换为高炉或烟熏炉。 */
    @Test
    void typeChangeRequiresCompletelyEmptyFurnace() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot snapshot = service.getOrCreate(ownerId, 0L);

        assertEquals(
                FurnaceService.FurnaceTypeChange.SUCCESS,
                service.changeType(ownerId, snapshot.furnaceId(), FurnaceType.BLAST_FURNACE, 0L)
        );
        service.replaceInput(ownerId, snapshot.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        assertEquals(
                FurnaceService.FurnaceTypeChange.NOT_EMPTY,
                service.changeType(ownerId, snapshot.furnaceId(), FurnaceType.SMOKER, 0L)
        );
        assertEquals(
                FurnaceType.BLAST_FURNACE,
                service.snapshot(ownerId, snapshot.furnaceId()).orElseThrow().type()
        );
        service.close();
    }

    /** 验证被拒绝的类型切换仍保存前置绝对时间结算产生的产物。 */
    @Test
    void rejectedTypeChangePersistsElapsedSettlement() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);
        int savesBeforeChange = repository.saved.size();

        assertEquals(
                FurnaceService.FurnaceTypeChange.NOT_EMPTY,
                service.changeType(ownerId, furnace.furnaceId(), FurnaceType.BLAST_FURNACE, 1_000L)
        );

        assertTrue(repository.saved.size() > savesBeforeChange);
        assertEquals(Material.IRON_INGOT, repository.saved.get(repository.saved.size() - 1).output().getType());
        service.close();
    }

    /** 验证升级系统可通过服务层原子更新完整状态并立即保存。 */
    @Test
    void updatesReservedUpgradeStateThroughServiceBoundary() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        FurnaceUpgradeState upgrades = new FurnaceUpgradeState(2, 3, 4, 5, 6, true, false, false);

        FurnaceSnapshot updated = service.updateUpgrades(
                ownerId, furnace.furnaceId(), upgrades, 1_000L
        ).orElseThrow();

        assertEquals(upgrades, updated.upgrades());
        assertEquals(upgrades, repository.saved.get(repository.saved.size() - 1).upgrades());
        service.close();
    }

    /** 验证 Folia 全局推进保存期间，同一熔炉的玩家事务必须等待而不能交错入队。 */
    @Test
    void saveSubmissionRemainsInsidePerFurnaceTransaction() throws Exception {
        BlockingRepository repository = new BlockingRepository();
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE, 2), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);
        repository.blockNextSave();
        ExecutorService workers = Executors.newFixedThreadPool(2);

        try {
            Future<?> globalAdvance = workers.submit(() -> service.advanceAll(1L, ignored -> true));
            assertTrue(repository.awaitBlockedSave());
            Future<?> playerMutation = workers.submit(() -> service.replaceInput(
                    ownerId,
                    furnace.furnaceId(),
                    new ItemStack(Material.IRON_ORE),
                    1L
            ));

            assertThrows(TimeoutException.class, () -> playerMutation.get(200L, TimeUnit.MILLISECONDS));
            repository.releaseBlockedSave();
            globalAdvance.get(2L, TimeUnit.SECONDS);
            playerMutation.get(2L, TimeUnit.SECONDS);

            long previousRevision = -1L;
            for (FurnaceData saved : repository.saved) {
                assertTrue(saved.revision() >= previousRevision);
                previousRevision = saved.revision();
            }
        } finally {
            repository.releaseBlockedSave();
            workers.shutdownNow();
            service.close();
        }
    }

    /** 验证购买的关键保存失败时不会在内存列表留下未持久化熔炉。 */
    @Test
    void failedPurchaseDoesNotLeaveInMemoryFurnace() {
        FailingCriticalRepository repository = new FailingCriticalRepository();
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        repository.failNextCritical();

        assertThrows(FurnacePersistenceException.class, () -> service.purchase(ownerId, 0L));
        assertTrue(service.list(ownerId).isEmpty());
        service.close();
    }

    /** 验证关键物品保存失败会恢复推进前的全部 FurnaceData 字段。 */
    @Test
    void criticalFailureRestoresCompleteFurnaceData() {
        FailingCriticalRepository repository = new FailingCriticalRepository();
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE, 2), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL, 2), 0L);
        service.advanceAll(400L, ignored -> true);
        service.checkpoint();
        FurnaceData before = repository.lastSaved();
        repository.failNextCritical();

        assertThrows(FurnacePersistenceException.class, () -> service.replaceInput(
                ownerId,
                furnace.furnaceId(),
                new ItemStack(Material.IRON_ORE),
                700L
        ));
        service.close();

        assertEquals(before, repository.lastSaved());
    }

    /** 解锁后的第二原料槽和第二燃料槽会进入同一绝对时间熔炼引擎。 */
    @Test
    void unlockedAdditionalSlotsParticipateInSmelting() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.changeUpgrades(
                ownerId,
                furnace.furnaceId(),
                new FurnaceUpgradeState(1, 1, 2, 2, 2, false, false, false),
                0L
        );

        service.replaceInput(
                ownerId, furnace.furnaceId(), 1, new ItemStack(Material.IRON_ORE), 0L
        );
        service.replaceFuel(
                ownerId, furnace.furnaceId(), 1, new ItemStack(Material.COAL), 0L
        );
        service.advanceAll(1_000L, ignored -> true);

        FurnaceSnapshot completed = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertNull(completed.inputs().get(1));
        assertNull(completed.fuels().get(1));
        assertEquals(Material.IRON_INGOT, completed.outputs().get(0).getType());
        service.close();
    }

    /** 离线熔炼解锁后，所有者离线仍按真实经过时间完成轮次。 */
    @Test
    void offlineUnlockAdvancesWhileOwnerIsOffline() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.changeUpgrades(
                ownerId,
                furnace.furnaceId(),
                FurnaceUpgradeState.initial().withUnlock(
                        org.katacr.kafurnace.upgrade.FurnaceUnlockType.OFFLINE_SMELTING, true
                ),
                0L
        );
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);

        service.advanceAll(1_000L, ignored -> false);

        FurnaceSnapshot completed = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(Material.IRON_INGOT, completed.output().getType());
        assertEquals(FurnaceState.RUNNING, completed.state());
        service.close();
    }

    /** 验证管理员代管物品时不会把离线且未解锁的所有者错误恢复为在线。 */
    @Test
    void delegatedItemMutationPreservesOfflinePause() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);
        service.advanceAll(1L, ignored -> false);
        FurnaceSnapshot paused = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();

        FurnaceSnapshot delegated = service.replaceInput(
                ownerId,
                furnace.furnaceId(),
                0,
                new ItemStack(Material.IRON_ORE, 2),
                1_000L,
                false
        );

        assertEquals(FurnaceState.PAUSED_OFFLINE, delegated.state());
        assertEquals(2, delegated.input().getAmount());
        assertNull(delegated.output());
        assertEquals(paused.cookElapsedMillis(), delegated.cookElapsedMillis());
        assertEquals(paused.burnRemainingMillis(), delegated.burnRemainingMillis());
        service.close();
    }

    /** 速度等级不改变已经推进的在途轮次，只缩短之后新开始的熔炼轮次。 */
    @Test
    void speedUpgradeAppliesOnlyToNewCycles() {
        FurnaceRecipeResolver recipes = (type, input) -> input != null && input.getType() == Material.IRON_ORE
                ? Optional.of(new FurnaceRecipeSpec(
                        "test:iron", new ItemStack(Material.IRON_INGOT), 1_000L, 0.5F
                ))
                : Optional.empty();
        FurnaceFuelRegistry fuels = fuel -> fuel != null && fuel.getType() == Material.COAL
                ? Optional.of(new FuelSpec(10_000L, null))
                : Optional.empty();
        FurnaceEngine engine = new FurnaceEngine(recipes, fuels, 64, new org.katacr.kafurnace.furnace.FurnaceUpgradeEffects() {
            /** 测试中燃料效率保持原值。 */
            @Override
            public double fuelDurationMultiplier(int level) {
                return 1.0D;
            }

            /** 二级速度翻倍。 */
            @Override
            public double smeltingSpeedMultiplier(int level) {
                return level == 2 ? 2.0D : 1.0D;
            }
        });
        FurnaceService service = new FurnaceService(
                engine, new InMemoryRepository(List.of()), 0L, 10
        );
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE, 2), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);
        service.advanceAll(250L, ignored -> true);
        service.changeUpgrades(
                ownerId,
                furnace.furnaceId(),
                FurnaceUpgradeState.initial().withLevel(
                        org.katacr.kafurnace.upgrade.FurnaceUpgradeType.SMELTING_SPEED, 2
                ),
                250L
        );

        service.advanceAll(1_000L, ignored -> true);

        FurnaceSnapshot afterFirst = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(1, afterFirst.output().getAmount());
        assertEquals(500L, afterFirst.cookTotalMillis());
        service.close();
    }

    /** 燃料效率升级保留已经点燃的燃料时长，只放大之后新点燃的燃料。 */
    @Test
    void fuelEfficiencyAppliesOnlyToNewlyIgnitedFuel() {
        FurnaceRecipeResolver recipes = (type, input) -> input != null && input.getType() == Material.IRON_ORE
                ? Optional.of(new FurnaceRecipeSpec(
                        "test:slow-iron", new ItemStack(Material.IRON_INGOT), 10_000L, 0.5F
                ))
                : Optional.empty();
        FurnaceFuelRegistry fuels = fuel -> fuel != null && fuel.getType() == Material.COAL
                ? Optional.of(new FuelSpec(1_000L, null))
                : Optional.empty();
        FurnaceEngine engine = new FurnaceEngine(recipes, fuels, 64, new org.katacr.kafurnace.furnace.FurnaceUpgradeEffects() {
            /** 二级燃料效率把新点燃燃料的时长翻倍。 */
            @Override
            public double fuelDurationMultiplier(int level) {
                return level == 2 ? 2.0D : 1.0D;
            }

            /** 测试中熔炼速度保持原值。 */
            @Override
            public double smeltingSpeedMultiplier(int level) {
                return 1.0D;
            }
        });
        FurnaceService service = new FurnaceService(
                engine, new InMemoryRepository(List.of()), 0L, 10
        );
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL, 2), 0L);
        service.advanceAll(250L, ignored -> true);

        FurnaceSnapshot beforeUpgrade = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(1_000L, beforeUpgrade.burnTotalMillis());
        assertEquals(750L, beforeUpgrade.burnRemainingMillis());

        service.changeUpgrades(
                ownerId,
                furnace.furnaceId(),
                FurnaceUpgradeState.initial().withLevel(
                        org.katacr.kafurnace.upgrade.FurnaceUpgradeType.FUEL_EFFICIENCY, 2
                ),
                250L
        );
        FurnaceSnapshot upgraded = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(1_000L, upgraded.burnTotalMillis());
        assertEquals(750L, upgraded.burnRemainingMillis());

        service.advanceAll(1_001L, ignored -> true);

        FurnaceSnapshot nextFuel = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(2_000L, nextFuel.burnTotalMillis());
        assertEquals(1_999L, nextFuel.burnRemainingMillis());
        service.close();
    }

    /** 完成通知的持久化批次只能成功认领一次，重复轮询不会重复发送。 */
    @Test
    void completionNotificationCanBeClaimedOnlyOnce() {
        InMemoryRepository repository = new InMemoryRepository(List.of());
        FurnaceService service = new FurnaceService(createEngine(), repository, 0L, 10);
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot furnace = service.getOrCreate(ownerId, 0L);
        service.changeUpgrades(
                ownerId,
                furnace.furnaceId(),
                FurnaceUpgradeState.initial().withUnlock(
                        org.katacr.kafurnace.upgrade.FurnaceUnlockType.COMPLETION_NOTIFICATION, true
                ),
                0L
        );
        service.replaceInput(ownerId, furnace.furnaceId(), new ItemStack(Material.IRON_ORE), 0L);
        service.replaceFuel(ownerId, furnace.furnaceId(), new ItemStack(Material.COAL), 0L);
        service.advanceAll(1_000L, ignored -> true);

        FurnaceSnapshot completed = service.snapshot(ownerId, furnace.furnaceId()).orElseThrow();
        assertEquals(1L, completed.completedBatchCycle());
        assertEquals(0L, completed.notifiedBatchCycle());

        FurnaceSnapshot claimed = service.claimCompletionNotification(
                ownerId, furnace.furnaceId(), 1_001L
        ).orElseThrow();
        assertEquals(1L, claimed.notifiedBatchCycle());
        assertTrue(service.claimCompletionNotification(
                ownerId, furnace.furnaceId(), 1_002L
        ).isEmpty());
        service.close();
    }

    /** 创建固定配方和燃料规则的服务层测试引擎。 */
    private FurnaceEngine createEngine() {
        FurnaceRecipeResolver recipes = (type, input) -> input != null && input.getType() == Material.IRON_ORE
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
        private int loadAllCalls;

        /** 创建预装指定数据库记录的内存仓库。 */
        private InMemoryRepository(List<FurnaceData> loaded) {
            this.loaded = List.copyOf(loaded);
        }

        /** 返回预装记录，并记录完整加载调用次数。 */
        @Override
        public List<FurnaceData> loadAll() {
            loadAllCalls++;
            return loaded;
        }

        /** 记录一次异步保存请求的不可变数据。 */
        @Override
        public void save(FurnaceData data) {
            saved.add(data);
        }

        /** 关键保存同样立即记录，模拟已经得到持久化确认。 */
        @Override
        public void saveCritical(FurnaceData data) {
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

    /** 提供可阻塞一次保存调用的仓库，用于验证 Folia 并发事务边界。 */
    private static final class BlockingRepository implements FurnaceRepository {
        private final List<FurnaceData> saved = new CopyOnWriteArrayList<>();
        private final AtomicBoolean blockNext = new AtomicBoolean();
        private final CountDownLatch saveBlocked = new CountDownLatch(1);
        private final CountDownLatch releaseSave = new CountDownLatch(1);

        /** 空仓库不预装熔炉。 */
        @Override
        public List<FurnaceData> loadAll() {
            return List.of();
        }

        /** 记录快照，并在测试要求时阻塞当前一次提交。 */
        @Override
        public void save(FurnaceData data) {
            saved.add(data);
            if (blockNext.compareAndSet(true, false)) {
                saveBlocked.countDown();
                try {
                    releaseSave.await(2L, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("阻塞保存测试被中断", exception);
                }
            }
        }

        /** 关键保存复用相同阻塞点，以验证事务监视器覆盖数据库确认阶段。 */
        @Override
        public void saveCritical(FurnaceData data) {
            save(data);
        }

        /** 关闭阶段记录最终快照。 */
        @Override
        public void flush(Collection<FurnaceData> data) {
            saved.addAll(data);
        }

        /** 测试仓库没有外部资源。 */
        @Override
        public void close() {
        }

        /** 指示下一次保存调用进入阻塞点。 */
        private void blockNextSave() {
            blockNext.set(true);
        }

        /** 等待后台推进进入保存阻塞点。 */
        private boolean awaitBlockedSave() throws InterruptedException {
            return saveBlocked.await(2L, TimeUnit.SECONDS);
        }

        /** 释放正在等待的保存调用。 */
        private void releaseBlockedSave() {
            releaseSave.countDown();
        }
    }

    /** 可按需拒绝下一次关键保存，并记录最终完整快照的测试仓库。 */
    private static final class FailingCriticalRepository implements FurnaceRepository {
        private final AtomicBoolean failNextCritical = new AtomicBoolean();
        private volatile FurnaceData lastSaved;

        /** 空仓库不预装熔炉。 */
        @Override
        public List<FurnaceData> loadAll() {
            return List.of();
        }

        /** 记录普通完整快照。 */
        @Override
        public void save(FurnaceData data) {
            lastSaved = data;
        }

        /** 在测试要求时拒绝关键快照，否则记录成功结果。 */
        @Override
        public void saveCritical(FurnaceData data) {
            if (failNextCritical.compareAndSet(true, false)) {
                throw new FurnacePersistenceException(
                        "test persistence failure",
                        new IllegalStateException("database unavailable")
                );
            }
            lastSaved = data;
        }

        /** 记录关闭阶段的最后一个最终快照。 */
        @Override
        public void flush(Collection<FurnaceData> data) {
            if (!data.isEmpty()) {
                lastSaved = data.iterator().next();
            }
        }

        /** 测试仓库没有外部资源。 */
        @Override
        public void close() {
        }

        /** 指示下一次关键保存抛出持久化异常。 */
        private void failNextCritical() {
            failNextCritical.set(true);
        }

        /** 返回最近一次记录的不可变完整快照。 */
        private FurnaceData lastSaved() {
            return lastSaved;
        }
    }
}
