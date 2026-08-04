package org.katacr.kafurnace.papi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.render.UiVariableFormatter;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证公开 PAPI 字段按玩家熔炉序号读取权威快照且具有稳定空值。 */
class FurnacePlaceholderResolverTest {
    /** 初始化 ItemStack 复制所需的最小 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证一号炉公开进度、预计剩余时间和三个虚拟槽数量。 */
    @Test
    void exposesFirstFurnaceProgressEstimateAndAmounts() {
        UUID ownerId = UUID.randomUUID();
        FurnaceSnapshot snapshot = snapshot(ownerId, 1);
        FurnacePlaceholderResolver resolver = new FurnacePlaceholderResolver(
                ignored -> List.of(snapshot),
                fuel -> fuel.getType() == Material.COAL
                        ? Optional.of(new FuelSpec(80_000L, null))
                        : Optional.empty()
        );

        assertEquals("25", resolver.resolve(ownerId, "1_cook_progress", 100_000L));
        assertEquals(
                "||||||||||||||||||||",
                ChatColor.stripColor(resolver.resolve(ownerId, "1_cook_progress_bar", 100_000L))
        );
        assertEquals(
                "||||||||||||||||||||",
                ChatColor.stripColor(resolver.resolve(ownerId, "1_burn_progress_bar", 100_000L))
        );
        assertEquals("2", resolver.resolve(ownerId, "1_cook_remaining_seconds", 100_000L));
        assertEquals("6", resolver.resolve(ownerId, "1_estimated_remaining_seconds", 100_000L));
        assertEquals("163", resolver.resolve(ownerId, "1_fuel_all_remaining_seconds", 100_000L));
        assertEquals("true", resolver.resolve(ownerId, "1_fuel_sufficient_for_all_input", 100_000L));
        assertEquals("3", resolver.resolve(ownerId, "1_input_amount", 100_000L));
        assertEquals("2", resolver.resolve(ownerId, "1_fuel_amount", 100_000L));
        assertEquals("1", resolver.resolve(ownerId, "1_output_amount", 100_000L));
        assertEquals("IRON_ORE", resolver.resolve(ownerId, "1_input_type", 100_000L));
    }

    /** 验证 1 到 10 之外的序号和未知字段不会伪造变量值。 */
    @Test
    void rejectsMalformedIndexAndUnknownFields() {
        FurnacePlaceholderResolver resolver = new FurnacePlaceholderResolver(ignored -> List.of());
        UUID ownerId = UUID.randomUUID();

        assertNull(resolver.resolve(ownerId, "0_input_amount", 0L));
        assertNull(resolver.resolve(ownerId, "11_input_amount", 0L));
        assertNull(resolver.resolve(ownerId, "first_input_amount", 0L));
        assertNull(resolver.resolve(ownerId, "1_unknown", 0L));
        assertNull(resolver.resolve(ownerId, "1_level", 0L));
        assertNull(resolver.resolve(ownerId, "1_burning_level", 0L));
        assertNull(resolver.resolve(ownerId, "1_smelting_level", 0L));
        assertNull(resolver.resolve(ownerId, "1_count", 0L));
    }

    /** 验证未购买的有效序号返回适合计分板和菜单展示的空值。 */
    @Test
    void returnsStableDefaultsForUnpurchasedFurnace() {
        FurnacePlaceholderResolver resolver = new FurnacePlaceholderResolver(ignored -> List.of());
        UUID ownerId = UUID.randomUUID();

        assertEquals("0", resolver.resolve(ownerId, "2_input_amount", 0L));
        assertEquals("AIR", resolver.resolve(ownerId, "2_output_type", 0L));
        assertEquals("IDLE", resolver.resolve(ownerId, "2_state", 0L));
        assertEquals("-", resolver.resolve(ownerId, "2_cook_all_finish_time", 0L));
        assertEquals("2", resolver.resolve(ownerId, "2_furnace_index", 0L));
        assertEquals("0", resolver.resolve(ownerId, "2_fuel_all_remaining_seconds", 0L));
        assertEquals("false", resolver.resolve(ownerId, "2_fuel_sufficient_for_all_input", 0L));
        assertEquals(
                "||||||||||||||||||||",
                ChatColor.stripColor(resolver.resolve(ownerId, "2_cook_progress_bar", 0L))
        );
    }

    /** 验证 PAPI 使用本地化布尔值、可配置时间，并允许读取稳定原始值。 */
    @Test
    void localizesDisplayValuesAndExposesRawAliases() {
        UUID ownerId = UUID.randomUUID();
        UiVariableFormatter formatter = new UiVariableFormatter(
                key -> Map.of(
                        "variables.boolean.true", "是",
                        "variables.boolean.false", "否"
                ).getOrDefault(key, key),
                "'year-'yyyy",
                "天",
                "时",
                "分",
                "秒"
        );
        FurnacePlaceholderResolver resolver = new FurnacePlaceholderResolver(
                ignored -> List.of(snapshot(ownerId, 1)),
                fuel -> Optional.empty(),
                FurnaceUpgradeEffects.NONE,
                formatter
        );

        assertEquals("是", resolver.resolve(ownerId, "1_offline_smelting", 100_000L));
        assertEquals("true", resolver.resolve(ownerId, "1_offline_smelting_raw", 100_000L));
        assertEquals("否", resolver.resolve(ownerId, "1_auto_output_delivery_enabled", 100_000L));
        assertEquals("false", resolver.resolve(ownerId, "1_auto_output_delivery_enabled_raw", 100_000L));
        assertEquals("2秒", resolver.resolve(ownerId, "1_cook_remaining_time", 100_000L));
        assertEquals("6秒", resolver.resolve(ownerId, "1_estimated_remaining_time", 100_000L));
        assertEquals("year-1970", resolver.resolve(ownerId, "1_cook_all_finish_time", 100_000L));

        assertEquals("否", resolver.resolve(ownerId, "2_fuel_sufficient_for_all_input", 100_000L));
        assertEquals("false", resolver.resolve(ownerId, "2_fuel_sufficient_for_all_input_raw", 100_000L));
        assertEquals("0秒", resolver.resolve(ownerId, "2_fuel_all_remaining_time", 100_000L));
    }

    /** 创建带有可验证时间、进度和物品数量的一号炉快照。 */
    private FurnaceSnapshot snapshot(UUID ownerId, int furnaceIndex) {
        return new FurnaceSnapshot(
                UUID.randomUUID(),
                ownerId,
                FurnaceState.RUNNING,
                new ItemStack(Material.IRON_ORE, 3),
                new ItemStack(Material.COAL, 2),
                new ItemStack(Material.IRON_INGOT),
                7L,
                0.25D,
                0.75D,
                500L,
                2_000L,
                3_000L,
                4_000L,
                12L,
                FurnaceType.FURNACE,
                furnaceIndex,
                new FurnaceUpgradeState(1, 1, 1, 1, 1, true, false, false),
                List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }
}
