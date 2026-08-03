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
    }

    /** 验证原料取空会清除进度，但已经点燃的燃料仍继续计时。 */
    @Test
    void removingInputResetsCookProgress() {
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

    /** 验证同签名原料只改变数量时不会丢失当前加工进度。 */
    @Test
    void changingOnlyInputAmountKeepsProgress() {
        VirtualFurnace furnace = createFurnace(2, 1);
        FurnaceEngine engine = createEngine();
        engine.advance(furnace, 400L, true);

        furnace.replaceInput(new ItemStack(Material.IRON_ORE, 1), 400L);

        assertEquals(400L, furnace.data().cookProgressMillis());
        assertEquals("test:iron", furnace.data().recipeKey());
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

    /** 验证燃料耗尽但仍有部分进度时进入等待状态并保留进度。 */
    @Test
    void partialCookWaitsWhenFuelRunsOut() {
        VirtualFurnace furnace = VirtualFurnace.create(UUID.randomUUID(), 0L);
        furnace.replaceInput(new ItemStack(Material.IRON_ORE), 0L);
        furnace.replaceFuel(new ItemStack(Material.COAL), 0L);
        FurnaceRecipeResolver recipes = input -> Optional.of(new FurnaceRecipeSpec(
                "test:iron", new ItemStack(Material.IRON_INGOT), 1_000L, 0.5F
        ));
        FurnaceFuelRegistry fuels = fuel -> fuel == null
                ? Optional.empty()
                : Optional.of(new FuelSpec(600L, null));
        FurnaceEngine engine = new FurnaceEngine(recipes, fuels, 64);

        engine.advance(furnace, 1_000L, true);

        assertEquals(FurnaceState.IDLE, furnace.data().state());
        assertEquals(600L, furnace.data().cookProgressMillis());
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
        return input -> input != null && input.getType() == Material.IRON_ORE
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
