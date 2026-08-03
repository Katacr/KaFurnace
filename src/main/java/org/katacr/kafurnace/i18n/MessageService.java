package org.katacr.kafurnace.i18n;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** 加载中英文语言文件、保留用户值并补全新版本缺失节点。 */
public final class MessageService {
    private static final String FALLBACK_LOCALE = "zh_CN";
    private static final String[] SUPPORTED_LOCALES = {"zh_CN", "en_US"};

    private final JavaPlugin plugin;
    private volatile Map<String, YamlConfiguration> languages = Map.of();
    private volatile String defaultLocale = FALLBACK_LOCALE;

    /** 创建绑定指定插件资源和数据目录的消息服务。 */
    public MessageService(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** 释放、增量更新并加载全部内置语言文件。 */
    public synchronized void initialize() {
        Map<String, YamlConfiguration> loaded = new HashMap<>();
        File languageFolder = new File(plugin.getDataFolder(), "lang");
        if (!languageFolder.isDirectory() && !languageFolder.mkdirs()) {
            plugin.getLogger().warning("无法创建语言目录，将尝试直接读取 JAR 内语言资源");
        }
        for (String locale : SUPPORTED_LOCALES) {
            YamlConfiguration language = loadLanguage(locale, languageFolder);
            if (language != null) {
                loaded.put(locale, language);
            }
        }
        languages = Map.copyOf(loaded);
        String configured = plugin.getConfig().getString("language", FALLBACK_LOCALE);
        if (configured != null && loaded.containsKey(configured)) {
            defaultLocale = configured;
        } else {
            defaultLocale = FALLBACK_LOCALE;
            plugin.getLogger().warning("不支持的 language 配置: " + configured + "，已回退到 " + FALLBACK_LOCALE);
        }
    }

    /** 返回默认语言中的消息，并替换成对出现的花括号参数。 */
    public String get(String key, String... replacements) {
        Map<String, YamlConfiguration> currentLanguages = languages;
        YamlConfiguration language = currentLanguages.getOrDefault(
                defaultLocale,
                currentLanguages.get(FALLBACK_LOCALE)
        );
        String message = language == null ? key : language.getString(key, key);
        if (message == null) {
            message = key;
        }
        message = replaceVersion(message, currentVersion());
        for (int index = 0; index + 1 < replacements.length; index += 2) {
            message = message.replace("{" + replacements[index] + "}", replacements[index + 1]);
        }
        return message;
    }

    /** 用插件描述中的实际版本替换内置版本变量，避免语言文件在升级后显示旧版本。 */
    static String replaceVersion(String message, String version) {
        return message.replace("{version}", version);
    }

    /** 返回运行插件版本；无插件描述的轻量测试环境使用 unknown。 */
    private String currentVersion() {
        return plugin == null || plugin.getDescription() == null
                ? "unknown"
                : plugin.getDescription().getVersion();
    }

    /** 返回已经转换传统 & 颜色代码的默认语言消息。 */
    public String colored(String key, String... replacements) {
        return ChatColor.translateAlternateColorCodes('&', get(key, replacements));
    }

    /** 从磁盘加载单个语言文件，磁盘不可用时回退到 JAR 资源。 */
    private YamlConfiguration loadLanguage(String locale, File languageFolder) {
        File languageFile = new File(languageFolder, locale + ".yml");
        try {
            if (!languageFile.isFile()) {
                plugin.saveResource("lang/" + locale + ".yml", false);
            }
            mergeMissingKeys(locale, languageFile);
            if (languageFile.isFile()) {
                return YamlConfiguration.loadConfiguration(languageFile);
            }
            return loadBundledFallback(locale);
        } catch (Exception exception) {
            plugin.getLogger().warning("加载语言文件 " + locale + " 失败: " + exception.getMessage());
            return loadBundledFallback(locale);
        }
    }

    /** 只把内置语言中的缺失节点写入用户文件，保留已有自定义值。 */
    private void mergeMissingKeys(String locale, File languageFile) throws Exception {
        if (!languageFile.isFile()) {
            return;
        }
        try (InputStream stream = plugin.getResource("lang/" + locale + ".yml")) {
            if (stream == null) {
                return;
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
            YamlConfiguration user = YamlConfiguration.loadConfiguration(languageFile);
            int added = mergeMissingValues(defaults, user);
            if (added > 0) {
                user.save(languageFile);
                plugin.getLogger().info("语言文件 " + locale + ".yml 已自动补全 " + added + " 个新节点");
            }
        }
    }

    /** 合并默认语言的缺失值与空配置节，并返回新增值数量。 */
    static int mergeMissingValues(YamlConfiguration defaults, YamlConfiguration user) {
        int added = copyMissingValues(defaults, user);
        ensureSectionsExist(defaults, user, "");
        return added;
    }

    /** 将默认配置中的缺失值复制到用户配置，并返回新增数量。 */
    private static int copyMissingValues(YamlConfiguration defaults, YamlConfiguration user) {
        int added = 0;
        for (String key : defaults.getKeys(true)) {
            if (!defaults.isConfigurationSection(key) && !user.contains(key)) {
                user.set(key, defaults.get(key));
                added++;
            }
        }
        return added;
    }

    /** 递归补齐空配置节，避免只有子节点时丢失结构。 */
    private static void ensureSectionsExist(
            ConfigurationSection defaults,
            YamlConfiguration user,
            String parentPath
    ) {
        for (String key : defaults.getKeys(false)) {
            String path = parentPath.isEmpty() ? key : parentPath + "." + key;
            ConfigurationSection child = defaults.getConfigurationSection(key);
            if (child == null) {
                continue;
            }
            if (!user.isConfigurationSection(path) && !user.contains(path)) {
                user.createSection(path);
            }
            ensureSectionsExist(child, user, path);
        }
    }

    /** 直接从插件资源读取语言，供磁盘释放或更新失败时使用。 */
    private YamlConfiguration loadBundledFallback(String locale) {
        try (InputStream stream = plugin.getResource("lang/" + locale + ".yml")) {
            if (stream == null) {
                plugin.getLogger().warning("找不到内置语言资源: " + locale + ".yml");
                return null;
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            plugin.getLogger().warning("读取内置语言资源 " + locale + " 失败: " + exception.getMessage());
            return null;
        }
    }
}
