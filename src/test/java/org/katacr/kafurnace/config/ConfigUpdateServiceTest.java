package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                config-version: 3
                language: zh_CN
                engine-interval-ticks: 5
                checkpoint-seconds: 30
                time_format: yyyy-MM-dd HH:mm:ss
                countdown_format:
                  day: 天
                  hour: 时
                  minute: 分
                  second: 秒
                """);

        Map<String, Object> userValues = ConfigUpdateService.extractUserValues(oldConfig);
        ConfigUpdateService.applySupportedUserValues(newConfig, userValues);

        assertEquals(4, newConfig.getInt("config-version"));
        assertEquals("en_US", newConfig.getString("language"));
        assertEquals(10, newConfig.getInt("engine-interval-ticks"));
        assertEquals(30, newConfig.getInt("checkpoint-seconds"));
        assertEquals("yyyy-MM-dd HH:mm:ss", newConfig.getString("time_format"));
        assertEquals("天", newConfig.getString("countdown_format.day"));
        assertFalse(newConfig.contains("removed-setting"));
    }

    /** V2 字符串倒计时格式不能覆盖 V3 配置节，新版四段默认值应完整保留。 */
    @Test
    void discardsLegacyCountdownScalarDuringV2ToV3Update() {
        YamlConfiguration oldConfig = load("""
                config-version: 2
                countdown_format: HH时mm分ss秒
                """);
        YamlConfiguration newConfig = load("""
                config-version: 3
                countdown_format:
                  day: 天
                  hour: 时
                  minute: 分
                  second: 秒
                """);

        ConfigUpdateService.applySupportedUserValues(
                newConfig,
                ConfigUpdateService.extractUserValues(oldConfig)
        );

        assertEquals(4, newConfig.getInt("config-version"));
        assertTrue(newConfig.isConfigurationSection("countdown_format"));
        assertEquals("天", newConfig.getString("countdown_format.day"));
        assertEquals("时", newConfig.getString("countdown_format.hour"));
        assertEquals("分", newConfig.getString("countdown_format.minute"));
        assertEquals("秒", newConfig.getString("countdown_format.second"));
    }

    /** 已使用四段结构的自定义时长文本属于同类型叶子值，升级时应继续保留。 */
    @Test
    void preservesCompatibleCountdownSectionValues() {
        YamlConfiguration current = load("""
                config-version: 2
                countdown_format:
                  day: 日
                  hour: 小时
                  minute: 分钟
                  second: 秒钟
                """);
        YamlConfiguration updated = load("""
                config-version: 3
                countdown_format:
                  day: 天
                  hour: 时
                  minute: 分
                  second: 秒
                """);

        ConfigUpdateService.applySupportedUserValues(
                updated,
                ConfigUpdateService.extractUserValues(current)
        );

        assertEquals("日", updated.getString("countdown_format.day"));
        assertEquals("小时", updated.getString("countdown_format.hour"));
        assertEquals("分钟", updated.getString("countdown_format.minute"));
        assertEquals("秒钟", updated.getString("countdown_format.second"));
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
