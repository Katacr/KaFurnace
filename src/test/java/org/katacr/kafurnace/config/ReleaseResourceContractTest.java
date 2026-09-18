package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** 验证发布默认配置、命令声明和双语资源保持同步。 */
class ReleaseResourceContractTest {
    /** 验证发布配置启用五 Tick 刷新并声明当前升级版本。 */
    @Test
    void bundledConfigUsesCurrentVersionAndRefreshInterval() {
        YamlConfiguration config = load("config.yml");

        assertEquals(4, config.getInt("config-version"));
        assertFalse(config.getBoolean("cross-server.enabled"));
        assertEquals(1, config.getInt("initial-furnace-count"));
        assertEquals(5L, config.getLong("engine-interval-ticks"));
        assertFalse(config.contains("offline-processing"));
        assertEquals("sqlite", config.getString("database.type"));
        assertEquals("furnaces.db", config.getString("database.sqlite.file_name"));
        assertEquals(256, config.getInt("database.write_queue_capacity"));
        assertEquals(3306, config.getInt("database.mysql.port"));
        assertEquals("kafurnace", config.getString("database.mysql.username"));
        assertEquals("", config.getString("database.mysql.password"));
        assertTrue(config.getString("database.mysql.params").contains("sslMode=VERIFY_IDENTITY"));
        assertEquals("yyyy年MM月dd日 HH:mm:ss", config.getString("time_format"));
        assertEquals("天", config.getString("countdown_format.day"));
        assertEquals("时", config.getString("countdown_format.hour"));
        assertEquals("分", config.getString("countdown_format.minute"));
        assertEquals("秒", config.getString("countdown_format.second"));
    }

    /** 验证插件命令、别名和管理权限存在。 */
    @Test
    void pluginDescriptorDeclaresReleaseCommandsAndPermissions() {
        YamlConfiguration plugin = load("plugin.yml");

        assertEquals("1.16", plugin.getString("api-version"));
        assertTrue(plugin.getBoolean("folia-supported"));
        assertTrue(plugin.getStringList("softdepend").contains("PlaceholderAPI"));
        assertTrue(plugin.getStringList("softdepend").contains("Vault"));
        assertTrue(plugin.getStringList("softdepend").contains("PlayerPoints"));
        assertTrue(plugin.getStringList("softdepend").contains("ItemsAdder"));
        assertTrue(plugin.getStringList("softdepend").contains("Oraxen"));
        assertTrue(plugin.getStringList("softdepend").contains("CraftEngine"));
        assertTrue(plugin.getStringList("commands.kafurnace.aliases").contains("kf"));
        assertEquals("kafurnace.use", plugin.getString("commands.kafurnace.permission"));
        assertEquals("op", plugin.getString("permissions.kafurnace.admin.default"));
        assertEquals("op", plugin.getString("permissions.kafurnace.admin.furnace.view.default"));
        assertEquals("op", plugin.getString("permissions.kafurnace.admin.furnace.modify.default"));
        assertEquals("op", plugin.getString("permissions.kafurnace.admin.furnace.open.default"));
        assertFalse(plugin.getBoolean("permissions.kafurnace.limit.furnaces.10.default"));
        assertFalse(plugin.getBoolean("permissions.kafurnace.limit.furnaces.9.default"));
        for (String property : Set.of(
                "input_slot", "fuel_slot", "output_slot", "fuel_efficiency", "smelting_speed"
        )) {
            assertFalse(plugin.getBoolean("permissions.kafurnace.limit.upgrade." + property + ".6.default"));
            assertFalse(plugin.getBoolean("permissions.kafurnace.limit.upgrade." + property + ".5.default"));
        }
        assertTrue(plugin.getBoolean("permissions.kafurnace.unlock.offline_smelting.default"));
        assertTrue(plugin.getBoolean("permissions.kafurnace.unlock.auto_output_delivery.default"));
        assertTrue(plugin.getBoolean("permissions.kafurnace.unlock.completion_notification.default"));
        assertTrue(plugin.getBoolean("permissions.kafurnace.type.furnace.default"));
        assertTrue(plugin.getBoolean("permissions.kafurnace.type.blast_furnace.default"));
        assertTrue(plugin.getBoolean("permissions.kafurnace.type.smoker.default"));
        YamlConfiguration upgrades = load("upgrades.yml");
        assertEquals(2, upgrades.getInt("config-version"));
        assertTrue(upgrades.contains("furnace_purchase.prices.1.price"));
        assertTrue(upgrades.contains("upgrades.smelting_speed.levels.6.price"));
    }

    /** 验证中英文语言文件拥有相同叶子键，避免切换语言后显示原始键名。 */
    @Test
    void bundledLanguagesExposeMatchingKeys() {
        YamlConfiguration chinese = load("lang/zh_CN.yml");
        YamlConfiguration english = load("lang/en_US.yml");

        assertEquals(leafKeys(chinese), leafKeys(english));
        assertTrue(chinese.contains("command.help.reload"));
        assertTrue(chinese.contains("command.help.open-index"));
        assertTrue(chinese.contains("command.admin.opened"));
        assertTrue(chinese.contains("command.ui-init.prompt"));
        assertTrue(chinese.contains("command.persistence-failed"));
        assertTrue(chinese.contains("inventory.type.blast_furnace"));
        assertTrue(chinese.contains("inventory.type.smoker"));
        assertEquals("是", chinese.getString("variables.boolean.true"));
        assertEquals("Points", english.getString("variables.provider.playerpoints"));
        assertTrue(chinese.getString("plugin.enabled").contains("{version}"));
        assertTrue(english.getString("command.help.header").contains("{version}"));
    }

    /** 返回 YAML 中全部非配置节节点。 */
    private Set<String> leafKeys(YamlConfiguration config) {
        return config.getKeys(true).stream()
                .filter(key -> !config.isConfigurationSection(key))
                .collect(Collectors.toSet());
    }

    /** 从测试 classpath 读取一份 UTF-8 YAML 资源。 */
    private YamlConfiguration load(String path) {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("测试资源中缺少 " + path);
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取 " + path, exception);
        }
    }
}
