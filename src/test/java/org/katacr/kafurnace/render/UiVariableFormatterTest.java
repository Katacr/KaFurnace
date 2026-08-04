package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证 UI/PAPI 标量本地化、原始值保留及两类可配置时间格式。 */
class UiVariableFormatterTest {
    /** 布尔值和经济标识应本地化，同时保留稳定的 _raw 配对变量。 */
    @Test
    void localizesScalarValuesAndPreservesRawValues() {
        UiVariableFormatter formatter = formatter("yyyy", "HH:mm:ss");

        Map<String, String> values = formatter.format(Map.of(
                "enabled", "true",
                "available", "false",
                "provider", "vault",
                "points_provider", "playerpoints"
        ));

        assertEquals("是", values.get("enabled"));
        assertEquals("true", values.get("enabled_raw"));
        assertEquals("否", values.get("available"));
        assertEquals("false", values.get("available_raw"));
        assertEquals("金币", values.get("provider"));
        assertEquals("vault", values.get("provider_raw"));
        assertEquals("点券", values.get("points_provider"));
        assertEquals("playerpoints", values.get("points_provider_raw"));
    }

    /** 剩余时间向上取整，已用和总时长向下取整，并生成全部兼容别名。 */
    @Test
    void createsConfiguredCountdownVariablesAndAliases() {
        UiVariableFormatter formatter = formatter("yyyy", "HH时mm分ss秒");

        Map<String, String> values = formatter.format(Map.of(
                "cook_elapsed_ms", "61500",
                "cook_total_ms", "3661000",
                "cook_remaining_ms", "61001",
                "cook_all_remaining_ms", "90061000",
                "burn_total_ms", "125000"
        ));

        assertEquals("00时01分01秒", values.get("cook_elapsed_time"));
        assertEquals("01时01分01秒", values.get("cook_total_time"));
        assertEquals("00时01分02秒", values.get("cook_remaining_time"));
        assertEquals("25时01分01秒", values.get("cook_all_remaining_time"));
        assertEquals("25时01分01秒", values.get("estimated_remaining_time"));
        assertEquals("00时02分05秒", values.get("fuel_time"));
    }

    /** time_format 应格式化理论完成时间，零时间戳继续显示不可用标记。 */
    @Test
    void formatsAbsoluteFinishTime() {
        UiVariableFormatter formatter = formatter("'year-'yyyy", "HH:mm:ss");

        Map<String, String> available = formatter.format(Map.of(
                "cook_all_finish_epoch_ms", "961027200000",
                "cook_all_finish_time", "legacy"
        ));
        Map<String, String> unavailable = formatter.format(Map.of(
                "cook_all_finish_epoch_ms", "0",
                "cook_all_finish_time", "-"
        ));

        assertEquals("year-2000", available.get("cook_all_finish_time"));
        assertEquals("-", unavailable.get("cook_all_finish_time"));
    }

    /** 无效的绝对时间或倒计时格式应阻止带歧义的启动和重载。 */
    @Test
    void rejectsInvalidPatterns() {
        assertThrows(IllegalArgumentException.class, () -> formatter("invalid", "HH:mm:ss"));
        assertThrows(IllegalArgumentException.class, () -> formatter("yyyy", "plain text"));
        assertThrows(IllegalArgumentException.class, () -> formatter("yyyy", "HH:'unfinished"));
    }

    /** 创建使用简体中文测试翻译的格式化器。 */
    private UiVariableFormatter formatter(String timeFormat, String countdownFormat) {
        Map<String, String> translations = Map.of(
                "variables.boolean.true", "是",
                "variables.boolean.false", "否",
                "variables.provider.vault", "金币",
                "variables.provider.playerpoints", "点券"
        );
        return new UiVariableFormatter(
                key -> translations.getOrDefault(key, key),
                timeFormat,
                countdownFormat
        );
    }
}
