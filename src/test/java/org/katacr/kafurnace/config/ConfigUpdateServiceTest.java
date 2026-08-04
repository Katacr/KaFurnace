package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** 验证配置升级时用户值、新默认键和废弃键的合并边界。 */
class ConfigUpdateServiceTest {
    /** 保留受支持用户值，不覆盖新键默认值，也不恢复废弃键。 */
    @Test
    void appliesOnlyUserValuesStillDeclaredByNewConfig() {
        YamlConfiguration oldConfig = load("""
                config-version: 0
                language: en_US
                engine-interval-ticks: 10
                removed-setting: true
                """);
        YamlConfiguration newConfig = load("""
                config-version: 2
                language: zh_CN
                engine-interval-ticks: 5
                checkpoint-seconds: 30
                time_format: yyyy-MM-dd HH:mm:ss
                countdown_format: HH:mm:ss
                """);

        Map<String, Object> userValues = ConfigUpdateService.extractUserValues(oldConfig);
        ConfigUpdateService.applySupportedUserValues(newConfig, userValues);

        assertEquals(2, newConfig.getInt("config-version"));
        assertEquals("en_US", newConfig.getString("language"));
        assertEquals(10, newConfig.getInt("engine-interval-ticks"));
        assertEquals(30, newConfig.getInt("checkpoint-seconds"));
        assertEquals("yyyy-MM-dd HH:mm:ss", newConfig.getString("time_format"));
        assertEquals("HH:mm:ss", newConfig.getString("countdown_format"));
        assertFalse(newConfig.contains("removed-setting"));
    }

    /** 验证 UI 文件升级只补齐缺失键，不覆盖已有槽位和材质自定义值。 */
    @Test
    void uiUpdatePreservesExistingValuesAndAddsMissingKeys() {
        YamlConfiguration defaults = load("""
                Layout: ['#########', '#i#f#o###']
                title: default
                button:
                  '#':
                    display:
                      material: GRAY_STAINED_GLASS_PANE
                """);
        YamlConfiguration user = load("""
                Layout: ['i f o    ']
                button:
                  '#':
                    display:
                      material: BLACK_STAINED_GLASS_PANE
                """);

        int added = FurnaceUiConfigService.copyMissingValues(defaults, user);

        assertEquals(1, added);
        assertEquals(List.of("i f o    "), user.getStringList("Layout"));
        assertEquals("default", user.getString("title"));
        assertEquals("BLACK_STAINED_GLASS_PANE", user.getString("button.#.display.material"));
    }

    /** 验证未来 UI 版本只补缺失值并推进版本，不改写已有自定义布局。 */
    @Test
    void uiUpdateAddsMissingValuesAndAdvancesVersion() {
        YamlConfiguration defaults = load("""
                ui-version: 2
                Layout: ['#i#f#o###']
                title: default
                """);
        YamlConfiguration user = load("""
                ui-version: 1
                Layout: ['i f o    ']
                """);

        int changed = FurnaceUiConfigService.mergeDefaultValues(defaults, user);

        assertEquals(2, changed);
        assertEquals(2, user.getInt("ui-version"));
        assertEquals(List.of("i f o    "), user.getStringList("Layout"));
        assertEquals("default", user.getString("title"));
    }

    /** 从内联 YAML 创建测试配置。 */
    private YamlConfiguration load(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }
}
