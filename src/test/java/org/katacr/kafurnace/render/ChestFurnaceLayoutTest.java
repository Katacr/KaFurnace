package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** 验证字符 Layout 的行宽、i/f/o 预留数量和按钮映射规则。 */
class ChestFurnaceLayoutTest {

    /** 验证发布的默认 Layout 使用完整六行箱子。 */
    @Test
    void bundledLayoutUsesSixRows() {
        FurnaceUiLayout layout = FurnaceUiLayout.from(defaultConfig());

        assertEquals(54, layout.inventorySize());
    }

    /** 验证默认 UI 使用直接文本并展示秒数与全部完成时间变量。 */
    @Test
    void bundledUiUsesDirectTextAndTimingVariables() {
        YamlConfiguration config = defaultConfig();
        String serialized = config.saveToString();

        assertEquals(1, config.getInt("ui-version"));
        assertFalse(serialized.contains("lang:"));
        assertFalse(serialized.contains("{level}"));
        assertTrue(serialized.contains("{fuel_efficiency_level}"));
        assertTrue(serialized.contains("{smelting_speed_level}"));
        assertTrue(serialized.contains("{cook_progress_bar}"));
        assertTrue(serialized.contains("{burn_progress_bar}"));
        assertTrue(serialized.contains("{burn_remaining_seconds}"));
        assertTrue(serialized.contains("{cook_all_finish_time}"));
        assertEquals(3, config.getStringList("button.P.display.lore").size());
        assertEquals(2, config.getStringList("button.B.display.lore").size());
        assertTrue(serialized.contains("{fuel_all_remaining_seconds}"));
    }

    /** 验证默认布局为原料、燃料和产物各预留六个不同位置。 */
    @Test
    void bundledLayoutReservesSixSlotsPerStorageType() {
        FurnaceUiLayout layout = FurnaceUiLayout.from(defaultConfig());

        assertEquals(6, layout.inputSlots().size());
        assertEquals(6, layout.fuelSlots().size());
        assertEquals(6, layout.outputSlots().size());
        assertEquals(3, Set.of(
                layout.inputSlots().get(0),
                layout.fuelSlots().get(0),
                layout.outputSlots().get(0)
        ).size());
    }

    /** 验证缺少任意一个固定功能字符时布局会被拒绝。 */
    @Test
    void missingRequiredStorageKeyIsRejected() {
        YamlConfiguration config = defaultConfig();
        config.set("Layout", config.getStringList("Layout").stream()
                .map(row -> row.replace('f', '#'))
                .toList());

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证任意固定功能字符超过六个预留位置时布局会被拒绝。 */
    @Test
    void moreThanSixReservedSlotsAreRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "i" + rows.get(0).substring(1));
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证每一行不是九个字符时布局会被拒绝。 */
    @Test
    void invalidRowWidthIsRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "########");
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证 Layout 使用没有 button 映射的新字符时布局会被拒绝。 */
    @Test
    void characterWithoutButtonDefinitionIsRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "X" + rows.get(0).substring(1));
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 从测试 classpath 读取实际发布的默认 UI 配置。 */
    private YamlConfiguration defaultConfig() {
        InputStream stream = getClass().getClassLoader().getResourceAsStream("templates/zh_CN/furnace.yml");
        if (stream == null) {
            throw new IllegalStateException("测试资源中缺少中文内置 furnace.yml");
        }
        try (InputStream input = stream) {
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取默认 UI 配置", exception);
        }
    }
}
