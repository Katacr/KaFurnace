package org.katacr.kafurnace.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.katacr.kafurnace.i18n.MessageService;

/** 通过版本检测、备份和用户值回写升级 KaFurnace 配置文件。 */
public final class ConfigUpdateService {
    private static final int CURRENT_CONFIG_VERSION = 3;
    private static final String VERSION_KEY = "config-version";

    private final JavaPlugin plugin;
    private final MessageService messages;

    /** 创建使用指定插件资源和本地化日志的配置更新服务。 */
    public ConfigUpdateService(JavaPlugin plugin, MessageService messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    /** 检查数据目录中的 config.yml，旧版本存在时执行可回退更新。 */
    public boolean updateIfNeeded() {
        File configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.isFile()) {
            return false;
        }
        YamlConfiguration current = YamlConfiguration.loadConfiguration(configFile);
        int oldVersion = current.getInt(VERSION_KEY, 0);
        if (oldVersion >= CURRENT_CONFIG_VERSION) {
            return false;
        }

        plugin.getLogger().info(messages.get(
                "config-update.detected",
                "old", Integer.toString(oldVersion),
                "new", Integer.toString(CURRENT_CONFIG_VERSION)
        ));
        Map<String, Object> userValues = extractUserValues(current);
        File backup = backup(configFile, oldVersion);
        if (backup == null) {
            return false;
        }

        try {
            replaceWithBundledConfig(configFile);
            restoreSupportedUserValues(configFile, userValues);
            plugin.getLogger().info(messages.get(
                    "config-update.update-success",
                    "old", Integer.toString(oldVersion),
                    "new", Integer.toString(CURRENT_CONFIG_VERSION)
            ));
            return true;
        } catch (Exception exception) {
            restoreBackup(backup, configFile);
            plugin.getLogger().warning(messages.get(
                    "config-update.update-failed",
                    "error", String.valueOf(exception.getMessage())
            ));
            return false;
        }
    }

    /** 提取用户可配置的标量与列表值，供新版默认文件选择性恢复。 */
    static Map<String, Object> extractUserValues(YamlConfiguration current) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String key : current.getKeys(true)) {
            if (key.equals(VERSION_KEY) || current.isConfigurationSection(key)) {
                continue;
            }
            Object value = current.get(key);
            if (value instanceof String
                    || value instanceof Boolean
                    || value instanceof Number
                    || value instanceof java.util.List<?>) {
                values.put(key, value);
            }
        }
        return values;
    }

    /** 创建带旧版本和时间戳的配置备份，失败时返回 null。 */
    private File backup(File configFile, int oldVersion) {
        String fileName = "config_v" + oldVersion + "_backup_" + System.currentTimeMillis() + ".yml";
        File backup = new File(configFile.getParentFile(), fileName);
        try {
            Files.copy(configFile.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            plugin.getLogger().info(messages.get("config-update.backup-success", "file", backup.getName()));
            return backup;
        } catch (IOException exception) {
            plugin.getLogger().warning(messages.get(
                    "config-update.backup-failed",
                    "error", String.valueOf(exception.getMessage())
            ));
            return null;
        }
    }

    /** 使用 JAR 内当前版本 config.yml 覆盖待更新文件。 */
    private void replaceWithBundledConfig(File configFile) throws IOException {
        try (InputStream stream = plugin.getResource("config.yml")) {
            if (stream == null) {
                throw new IOException("JAR 内缺少 config.yml");
            }
            Files.copy(stream, configFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 只把新版仍声明的用户键写回，废弃或未知键保留在备份中。 */
    private void restoreSupportedUserValues(File configFile, Map<String, Object> userValues) throws IOException {
        YamlConfiguration updated = YamlConfiguration.loadConfiguration(configFile);
        applySupportedUserValues(updated, userValues);
        updated.save(configFile);
    }

    /** 把新版仍存在且节点类型兼容的用户键应用到默认配置，并设置当前版本号。 */
    static void applySupportedUserValues(YamlConfiguration updated, Map<String, Object> userValues) {
        for (Map.Entry<String, Object> entry : userValues.entrySet()) {
            Object defaultValue = updated.get(entry.getKey());
            if (updated.contains(entry.getKey()) && hasCompatibleType(defaultValue, entry.getValue())) {
                updated.set(entry.getKey(), entry.getValue());
            }
        }
        updated.set(VERSION_KEY, CURRENT_CONFIG_VERSION);
    }

    /** 判断旧用户值能否安全写入新版默认节点，避免标量覆盖配置节等结构变化。 */
    private static boolean hasCompatibleType(Object defaultValue, Object userValue) {
        if (defaultValue instanceof String) {
            return userValue instanceof String;
        }
        if (defaultValue instanceof Boolean) {
            return userValue instanceof Boolean;
        }
        if (defaultValue instanceof Number) {
            return userValue instanceof Number;
        }
        if (defaultValue instanceof java.util.List<?>) {
            return userValue instanceof java.util.List<?>;
        }
        return false;
    }

    /** 更新中途失败时尽力把原始备份恢复为活动配置。 */
    private void restoreBackup(File backup, File configFile) {
        try {
            Files.copy(backup.toPath(), configFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            plugin.getLogger().severe("恢复配置备份失败: " + exception.getMessage());
        }
    }
}
