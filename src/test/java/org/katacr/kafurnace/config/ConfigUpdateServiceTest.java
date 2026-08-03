package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.StringReader;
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
                config-version: 1
                language: zh_CN
                engine-interval-ticks: 5
                checkpoint-seconds: 30
                """);

        Map<String, Object> userValues = ConfigUpdateService.extractUserValues(oldConfig);
        ConfigUpdateService.applySupportedUserValues(newConfig, userValues);

        assertEquals(1, newConfig.getInt("config-version"));
        assertEquals("en_US", newConfig.getString("language"));
        assertEquals(10, newConfig.getInt("engine-interval-ticks"));
        assertEquals(30, newConfig.getInt("checkpoint-seconds"));
        assertFalse(newConfig.contains("removed-setting"));
    }

    /** 从内联 YAML 创建测试配置。 */
    private YamlConfiguration load(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }
}
