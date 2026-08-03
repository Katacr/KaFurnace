package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证 UI 内置变量使用快照原始时间并正确估算全部原料耗时。 */
class FurnaceUiVariablesTest {
    /** 初始化 ItemStack 复制所需的最小 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证熔炼、燃料和输入队列变量同时提供毫秒、秒和百分比。 */
    @Test
    void exposesTimingProgressAndEstimatedCompletionVariables() {
        FurnaceSnapshot snapshot = new FurnaceSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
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
                FurnaceType.BLAST_FURNACE,
                2,
                new FurnaceUpgradeState(2, 3, 4, 5, 6, true, false, false),
                java.util.List.of(), java.util.List.of(), java.util.List.of(),
                0, 0L, 0L
        );

        Map<String, String> variables = FurnaceUiVariables.from(
                snapshot,
                "熔炼中",
                100_000L,
                fuel -> fuel.getType() == Material.COAL
                        ? Optional.of(new FuelSpec(80_000L, null))
                        : Optional.empty()
        );

        assertEquals("25", variables.get("cook_progress"));
        assertEquals("&b|||||&8|||||||||||||||", variables.get("cook_progress_bar"));
        assertEquals("0.5", variables.get("cook_elapsed_seconds"));
        assertEquals("0.5", variables.get("cook_progress_seconds"));
        assertEquals("2", variables.get("cook_remaining_seconds"));
        assertEquals("25", variables.get("burn_progress"));
        assertEquals("75", variables.get("burn_remaining_percent"));
        assertEquals("&6|||||||||||||||&8|||||", variables.get("burn_progress_bar"));
        assertEquals("1", variables.get("fuel_elapsed_seconds"));
        assertEquals("4", variables.get("fuel_time_seconds"));
        assertEquals("1", variables.get("burn_progress_seconds"));
        assertEquals("3", variables.get("fuel_remaining_seconds"));
        assertEquals("163000", variables.get("fuel_all_remaining_ms"));
        assertEquals("163", variables.get("fuel_all_remaining_seconds"));
        assertEquals("true", variables.get("fuel_sufficient_for_all_input"));
        assertEquals("6", variables.get("cook_all_total_seconds"));
        assertEquals("6", variables.get("cook_all_remaining_seconds"));
        assertEquals("6", variables.get("estimated_all_seconds"));
        assertEquals("6", variables.get("estimated_remaining_seconds"));
        assertEquals("105500", variables.get("cook_all_finish_epoch_ms"));
        assertNotEquals("-", variables.get("cook_all_finish_time"));
        assertEquals("3", variables.get("input_amount"));
        assertEquals("IRON_ORE", variables.get("input_type"));
        assertEquals("RUNNING", variables.get("state_id"));
        assertEquals("2", variables.get("fuel_efficiency_level"));
        assertEquals("3", variables.get("smelting_speed_level"));
        assertEquals("4", variables.get("input_slot_level"));
        assertEquals("5", variables.get("fuel_slot_level"));
        assertEquals("6", variables.get("output_slot_level"));
        assertEquals("true", variables.get("offline_smelting_enabled"));
        assertEquals(20, visibleLength(variables.get("cook_progress_bar")));
        assertEquals(20, visibleLength(variables.get("burn_progress_bar")));
    }

    /** 没有可估算的有效熔炼轮次时不显示误导性的当前完成时间。 */
    @Test
    void unavailableCompletionEstimateUsesEmptyDisplayValue() {
        FurnaceSnapshot snapshot = new FurnaceSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                FurnaceState.IDLE,
                null,
                null,
                null,
                0L,
                0.0D,
                0.0D,
                0L,
                0L,
                0L,
                0L,
                0L,
                FurnaceType.FURNACE,
                1,
                FurnaceUpgradeState.initial(),
                java.util.List.of(), java.util.List.of(), java.util.List.of(),
                0, 0L, 0L
        );

        Map<String, String> variables = FurnaceUiVariables.from(snapshot, "空闲", 100_000L);

        assertEquals("0", variables.get("cook_all_finish_epoch_ms"));
        assertEquals("-", variables.get("cook_all_finish_time"));
        assertEquals("0", variables.get("fuel_all_remaining_seconds"));
        assertEquals("false", variables.get("fuel_sufficient_for_all_input"));
    }

    /** 计算去除传统颜色代码后的进度条可见字符数。 */
    private int visibleLength(String value) {
        return value.replaceAll("&[0-9a-fk-or]", "").length();
    }
}
