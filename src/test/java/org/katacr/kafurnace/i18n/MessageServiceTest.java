package org.katacr.kafurnace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** 验证语言文件升级只补缺失键而不覆盖用户翻译。 */
class MessageServiceTest {
    /** 验证已有自定义值保留，同时新增嵌套消息被补齐。 */
    @Test
    void preservesExistingValuesAndAddsMissingKeys() {
        YamlConfiguration defaults = load("""
                inventory:
                  title: Default title
                  status: Default status
                command:
                  player-only: Default command
                """);
        YamlConfiguration user = load("""
                inventory:
                  title: Custom title
                """);

        int added = MessageService.mergeMissingValues(defaults, user);

        assertEquals(2, added);
        assertEquals("Custom title", user.getString("inventory.title"));
        assertEquals("Default status", user.getString("inventory.status"));
        assertEquals("Default command", user.getString("command.player-only"));
    }

    /** 验证默认语言中的空配置节也会出现在用户文件结构中。 */
    @Test
    void createsMissingEmptySections() {
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.createSection("future.empty-section");
        YamlConfiguration user = new YamlConfiguration();

        MessageService.mergeMissingValues(defaults, user);

        assertTrue(user.isConfigurationSection("future.empty-section"));
    }

    /** 验证语言中的版本变量使用插件实际版本，不需要每次发布手工改翻译。 */
    @Test
    void replacesBundledVersionVariable() {
        assertEquals(
                "KaFurnace V1.2.3 enabled",
                MessageService.replaceVersion("KaFurnace V{version} enabled", "1.2.3")
        );
    }

    /** 从内联 YAML 创建测试配置。 */
    private YamlConfiguration load(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }
}
