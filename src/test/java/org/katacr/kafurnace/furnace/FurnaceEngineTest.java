package org.katacr.kafurnace.furnace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证绝对时间虚拟熔炉状态机及中途物品变化规则。 */
class FurnaceEngineTest {
    private static final long COOK_MILLIS = 1_000L;
    private static final long FUEL_MILLIS = 10_000L;

    /** 初始化基础 ItemStack 相似性判断所需的最小 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证一次延迟推进能按真实经过时间结算多轮并保留余量进度。 */
    @Test
    void catchesUpUsingAbsoluteElapsedTime() {
        VirtualFurnace furnace = createFurnace(3, 1);
        FurnaceEngine engine = createEngine();

        assertTrue(engine.advance(furnace, 2_500L, true));

        FurnaceData data = furnace.data();
        assertEquals(2, data.output().getAmount());
        assertEquals(1, data.input().getAmount());
        assertEquals(500L, data.cookProgressMillis());
        assertEquals(7_500L, data.burnRemainingMillis());
        assertEquals(2L, data.cycle());

        FurnaceSnapshot snapshot = furnace.snapshot();
        assertEquals(500L, snapshot.cookElapsedMillis());
        assertEquals(COOK_MILLIS, snapshot.cookTotalMillis());
        assertEquals(7_500L, snapshot.burnRemainingMillis());
        assertEquals(FUEL_MILLIS, snapshot.burnTotalMillis());
    }

    /** 验证时钟回拨或跨线程乱序时间戳不会把推进基线倒退并重复计时。 */
    @Test
    void olderTimestampDoesNotMoveAbsoluteTimeBaselineBackward() {
        VirtualFurnace furnace = createFurnace(1, 1);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 500L, true);

        assertFalse(engine.advance(furnace, 400L, true));
        engine.advance(furnace, 900L, true);

        assertNull(furnace.data().output());
        assertEquals(900L, furnace.data().cookProgressMillis());
        assertEquals(900L, furnace.data().lastAdvancedAt());
    }

    /** 验证熔炼中取空原料会取消当前轮，不能继续生成产物。 */
    @Test
    void removingInputCancelsCurrentCook() {
        VirtualFurnace furnace = createFurnace(2, 1);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 400L, true);

        furnace.replaceInput(null, 400L);
        engine.advance(furnace, 1_000L, true);

        FurnaceData data = furnace.data();
        assertNull(data.input());
        assertNull(data.output());
        assertNull(data.recipeKey());
        assertEquals(0L, data.cookProgressMillis());
        assertEquals(9_000L, data.burnRemainingMillis());
    }

    /** 验证只改变同类原料数量不会丢失当前加工进度。 */
    @Test
    void changingOnlyInputAmountKeepsProgress() {
        VirtualFurnace furnace = createFurnace(2, 1);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 400L, true);

        furnace.replaceInput(new ItemStack(Material.IRON_ORE, 1), 400L);

        assertEquals(400L, furnace.data().cookProgressMillis());
        assertEquals("test:iron", furnace.data().recipeKey());
    }

    /** 验证加工开始后原料仍留在可见输入槽，尚未完成时不扣料。 */
    @Test
    void startingCookKeepsInputVisibleUntilCompletion() {
        VirtualFurnace furnace = createFurnace(2, 1);

        createEngine().advance(furnace, 1L, true);

        FurnaceData data = furnace.data();
        assertEquals(2, data.input().getAmount());
        assertNull(data.output());
        assertEquals(1L, data.cookProgressMillis());
    }

    /** 验证中途换料会取消旧配方进度，并从零开始加工新原料。 */
    @Test
    void replacingInputResetsProgressAndUsesNewRecipe() {
        VirtualFurnace furnace = createFurnace(2, 1);
        FurnaceRecipeResolver recipes = (type, input) -> {
            if (input == null) {
                return Optional.empty();
            }
            if (input.getType() == Material.IRON_ORE) {
                return Optional.of(new FurnaceRecipeSpec(
                        "test:iron", new ItemStack(Material.IRON_INGOT), COOK_MILLIS, 0.5F
                ));
            }
            if (input.getType() == Material.GOLD_ORE) {
                return Optional.of(new FurnaceRecipeSpec(
                        "test:gold", new ItemStack(Material.GOLD_INGOT), COOK_MILLIS, 1.0F
                ));
            }
            return Optional.empty();
        };
        FurnaceEngine engine = new FurnaceEngine(recipes, createFuelRegistry(), 64);
        engine.advance(furnace, 400L, true);

        furnace.replaceInput(new ItemStack(Material.GOLD_ORE), 400L);
        engine.advance(furnace, 500L, true);
        assertEquals(FurnaceState.RUNNING, furnace.data().state());
        engine.advance(furnace, 1_000L, true);
        assertNull(furnace.data().output());
        assertEquals(600L, furnace.data().cookProgressMillis());
        engine.advance(furnace, 1_400L, true);

        FurnaceData data = furnace.data();
        assertEquals(Material.GOLD_INGOT, data.output().getType());
        assertNull(data.input());
    }

    /** 验证缺少燃料时原料仍留在等待槽，不会提前进入在制状态。 */
    @Test
    void inputWaitsInQueueUntilFuelIsAvailable() {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.replaceInput(new ItemStack(Material.IRON_ORE), 0L);

        createEngine().advance(furnace, 1_000L, true);

        assertEquals(1, furnace.data().input().getAmount());
        assertEquals(FurnaceState.IDLE, furnace.data().state());
    }

    /** 验证一轮精确完成时只扣除已完成的一个原料，不提前扣下一件。 */
    @Test
    void exactCompletionImmediatelyStartsNextQueuedItem() {
        VirtualFurnace furnace = createFurnace(2, 1);

        createEngine().advance(furnace, COOK_MILLIS, true);

        FurnaceData data = furnace.data();
        assertEquals(1, data.output().getAmount());
        assertEquals(1, data.input().getAmount());
        assertEquals(0L, data.cookProgressMillis());
    }

    /** 验证取走燃料槽余量不会取消当前已经点燃的燃烧周期。 */
    @Test
    void removingStoredFuelDoesNotCancelActiveBurn() {
        VirtualFurnace furnace = createFurnace(2, 2);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 100L, true);

        furnace.replaceFuel(null, 100L);
        engine.advance(furnace, 2_100L, true);

        FurnaceData data = furnace.data();
        assertEquals(2, data.output().getAmount());
        assertNull(data.input());
        assertNull(data.fuel());
        assertEquals(7_900L, data.burnRemainingMillis());
    }

    /** 验证结果满时不消耗原料或未点燃燃料，腾出空间后可继续。 */
    @Test
    void fullOutputBlocksWithoutConsumingInput() {
        VirtualFurnace furnace = createFurnace(1, 1);
        FurnaceEngine engine = createEngine();
        furnace.output = new ItemStack(Material.IRON_INGOT, 64);

        engine.advance(furnace, 1_000L, true);

        FurnaceData blocked = furnace.data();
        assertEquals(FurnaceState.BLOCKED_OUTPUT, blocked.state());
        assertEquals(1, blocked.input().getAmount());
        assertEquals(1, blocked.fuel().getAmount());
        assertEquals(0L, blocked.burnRemainingMillis());

        furnace.extractOutput(1, 1_000L);
        engine.advance(furnace, 2_000L, true);
        assertEquals(64, furnace.data().output().getAmount());
        assertNull(furnace.data().input());
    }

    /** 验证离线区间完全暂停，上线后仅从新的时间基线继续。 */
    @Test
    void offlineTimeIsPaused() {
        VirtualFurnace furnace = createFurnace(1, 1);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 500L, true);
        engine.advance(furnace, 600L, false);

        assertFalse(engine.advance(furnace, 50_000L, false));
        assertNull(furnace.data().output());
        assertEquals(600L, furnace.data().cookProgressMillis());

        engine.advance(furnace, 50_000L, true);
        engine.advance(furnace, 50_400L, true);
        assertEquals(1, furnace.data().output().getAmount());
    }

    /** 验证部分提取产物会按数量比例拆分待结算经验。 */
    @Test
    void outputExperienceIsSplitProportionally() {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.output = new ItemStack(Material.IRON_INGOT, 4);
        furnace.outputExperience = 2.0D;

        FurnaceExtraction extraction = furnace.extractOutput(2, 10L).orElseThrow();

        assertEquals(2, extraction.item().getAmount());
        assertEquals(1.0D, extraction.experience(), 0.000_001D);
        assertEquals(2, furnace.data().output().getAmount());
        assertEquals(1.0D, furnace.data().outputExperience(), 0.000_001D);
    }

    /** 验证无法收回显示副本时的守恒扣除会同步减少虚拟物品和结果经验。 */
    @Test
    void displayForfeitDebitsVirtualSlotsAndOutputExperience() {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.input = new ItemStack(Material.IRON_ORE, 3);
        furnace.output = new ItemStack(Material.IRON_INGOT, 2);
        furnace.outputExperience = 1.0D;

        assertEquals(2, furnace.forfeitDisplayedItem(new ItemStack(Material.IRON_ORE), 2, 10L));
        assertEquals(1, furnace.forfeitDisplayedItem(new ItemStack(Material.IRON_INGOT), 1, 20L));

        assertEquals(1, furnace.data().input().getAmount());
        assertEquals(1, furnace.data().output().getAmount());
        assertEquals(0.5D, furnace.data().outputExperience(), 0.000_001D);
    }

    /** 验证燃料耗尽但仍有部分进度时进入等待状态并保留进度。 */
    @Test
    void partialCookWaitsWhenFuelRunsOut() {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.replaceInput(new ItemStack(Material.IRON_ORE), 0L);
        furnace.replaceFuel(new ItemStack(Material.COAL), 0L);
        FurnaceRecipeResolver recipes = (type, input) -> Optional.of(new FurnaceRecipeSpec(
                "test:iron", new ItemStack(Material.IRON_INGOT), 1_000L, 0.5F
        ));
        FurnaceFuelRegistry fuels = fuel -> fuel == null
                ? Optional.empty()
                : Optional.of(new FuelSpec(600L, null));
        FurnaceEngine engine = new FurnaceEngine(recipes, fuels, 64);

        engine.advance(furnace, 1_000L, true);

        assertEquals(FurnaceState.IDLE, furnace.data().state());
        assertEquals(600L, furnace.data().cookProgressMillis());
        assertEquals(Material.IRON_ORE, furnace.data().input().getType());
        assertNull(furnace.data().output());
    }

    /** 验证单次结算达到上限后会保留未处理时间供后续推进。 */
    @Test
    void settlementLimitDefersRemainingElapsedTime() {
        VirtualFurnace furnace = createFurnace(5, 1);
        FurnaceEngine engine = new FurnaceEngine(
                createRecipeResolver(),
                createFuelRegistry(),
                2
        );

        engine.advance(furnace, 5_000L, true);
        assertEquals(2, furnace.data().output().getAmount());
        assertEquals(2_000L, furnace.data().lastAdvancedAt());

        engine.advance(furnace, 5_000L, true);
        assertEquals(4, furnace.data().output().getAmount());
        assertEquals(4_000L, furnace.data().lastAdvancedAt());
    }

    /** 验证后台引擎按普通熔炉、高炉和烟熏炉类型隔离配方。 */
    @Test
    void cookingTypeSelectsDedicatedRecipe() {
        FurnaceRecipeResolver resolver = new FurnaceRecipeResolver() {
            /** 为每种设备返回可区分的测试产物。 */
            @Override
            public Optional<FurnaceRecipeSpec> resolve(FurnaceType type, ItemStack input) {
                Material result = switch (type) {
                    case FURNACE -> Material.IRON_INGOT;
                    case BLAST_FURNACE -> Material.GOLD_INGOT;
                    case SMOKER -> Material.COOKED_BEEF;
                };
                return Optional.of(new FurnaceRecipeSpec(
                        "test:" + type.name().toLowerCase(), new ItemStack(result), 1_000L, 0.0F
                ));
            }
        };
        FurnaceEngine engine = new FurnaceEngine(resolver, createFuelRegistry(), 64);

        for (FurnaceType type : FurnaceType.values()) {
            VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 1, type, 0L);
            furnace.replaceInput(new ItemStack(Material.IRON_ORE), 0L);
            furnace.replaceFuel(new ItemStack(Material.COAL), 0L);
            engine.advance(furnace, 1_000L, true);

            Material expected = switch (type) {
                case FURNACE -> Material.IRON_INGOT;
                case BLAST_FURNACE -> Material.GOLD_INGOT;
                case SMOKER -> Material.COOKED_BEEF;
            };
            assertEquals(expected, furnace.data().output().getType());
        }
    }

    /** 创建装有指定原料和煤炭的测试熔炉。 */
    private VirtualFurnace createFurnace(int inputAmount, int fuelAmount) {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.replaceInput(new ItemStack(Material.IRON_ORE, inputAmount), 0L);
        furnace.replaceFuel(new ItemStack(Material.COAL, fuelAmount), 0L);
        return furnace;
    }

    /** 创建使用固定一秒配方和十秒燃料的确定性测试引擎。 */
    private FurnaceEngine createEngine() {
        return new FurnaceEngine(createRecipeResolver(), createFuelRegistry(), 64);
    }

    /** 创建只接受铁矿石的固定测试配方解析器。 */
    private FurnaceRecipeResolver createRecipeResolver() {
        return (type, input) -> input != null && input.getType() == Material.IRON_ORE
                ? Optional.of(new FurnaceRecipeSpec(
                        "test:iron",
                        new ItemStack(Material.IRON_INGOT),
                        COOK_MILLIS,
                        0.5F
                ))
                : Optional.empty();
    }

    /** 创建只接受煤炭的固定测试燃料注册表。 */
    private FurnaceFuelRegistry createFuelRegistry() {
        return fuel -> fuel != null && fuel.getType() == Material.COAL && fuel.getAmount() > 0
                ? Optional.of(new FuelSpec(FUEL_MILLIS, null))
                : Optional.empty();
    }
}
