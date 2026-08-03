package org.katacr.kafurnace.config;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.render.FurnaceUiLayout;
import org.katacr.kafurnace.render.NavigationUiLayout;

/** 管理双语内置模板、按需安装和三份外部 UI 配置的增量更新。 */
public final class FurnaceUiConfigService {
    private static final Set<String> SUPPORTED_LOCALES = Set.of("zh_CN", "en_US");
    private static final List<String> MENU_FILES = List.of("main.yml", "furnace.yml", "upgrade.yml");

    private final JavaPlugin plugin;
    private final MessageService messages;

    /** 创建使用插件数据目录和本地化日志的 UI 配置服务。 */
    public FurnaceUiConfigService(JavaPlugin plugin, MessageService messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    /** 加载三份外部菜单；缺失或无效时仅使用 JAR 内模板，不写磁盘。 */
    public LoadedUi loadBundle() {
        String locale = configuredLocale();
        File uiFolder = new File(plugin.getDataFolder(), "ui");
        FurnaceUiLayout furnace = loadMenu(
                uiFolder,
                locale,
                "furnace.yml",
                FurnaceUiLayout::from
        );
        NavigationUiLayout main = loadMenu(
                uiFolder,
                locale,
                "main.yml",
                NavigationUiLayout::main
        );
        NavigationUiLayout upgrade = loadMenu(
                uiFolder,
                locale,
                "upgrade.yml",
                NavigationUiLayout::upgrade
        );
        return new LoadedUi(furnace, main, upgrade, isInstalled());
    }

    /** 判断全部三份外部菜单是否已经由管理员完成初始化。 */
    public boolean isInstalled() {
        return isInstalled(new File(plugin.getDataFolder(), "ui").toPath());
    }

    /** 只检查指定目录中的菜单完整性，不创建目录或文件。 */
    static boolean isInstalled(Path uiFolder) {
        if (!Files.isDirectory(uiFolder)) {
            return false;
        }
        return MENU_FILES.stream().allMatch(name -> Files.isRegularFile(uiFolder.resolve(name)));
    }

    /** 按所选语言释放缺失菜单，使用已有文件时绝不覆盖用户内容。 */
    public InstallResult install(String locale) {
        return install(
                new File(plugin.getDataFolder(), "ui").toPath(),
                locale,
                plugin::getResource
        );
    }

    /** 预读全部缺失模板后写入指定目录，供运行时安装和文件边界测试共用。 */
    static InstallResult install(
            Path uiFolder,
            String locale,
            Function<String, InputStream> resourceLoader
    ) {
        if (!SUPPORTED_LOCALES.contains(locale)) {
            return new InstallResult(false, 0, locale, "unsupported locale");
        }
        try {
            Map<String, byte[]> pending = new LinkedHashMap<>();
            for (String fileName : MENU_FILES) {
                Path target = uiFolder.resolve(fileName);
                if (Files.isRegularFile(target)) {
                    continue;
                }
                String resource = templatePathFor(locale, fileName);
                try (InputStream stream = resourceLoader.apply(resource)) {
                    if (stream == null) {
                        throw new IllegalStateException("JAR 内缺少 " + resource);
                    }
                    pending.put(fileName, stream.readAllBytes());
                }
            }
            Files.createDirectories(uiFolder);
            for (Map.Entry<String, byte[]> entry : pending.entrySet()) {
                try (InputStream stream = new ByteArrayInputStream(entry.getValue())) {
                    Files.copy(stream, uiFolder.resolve(entry.getKey()));
                }
            }
            return new InstallResult(true, pending.size(), locale, null);
        } catch (Exception exception) {
            return new InstallResult(false, 0, locale, String.valueOf(exception.getMessage()));
        }
    }

    /** 加载单份外部菜单并补齐缺失值，失败时回退到相同语言的内置模板。 */
    private <T> T loadMenu(
            File uiFolder,
            String locale,
            String fileName,
            Function<YamlConfiguration, T> parser
    ) {
        File userFile = new File(uiFolder, fileName);
        String templateLocale = locale;
        if (userFile.isFile()) {
            YamlConfiguration existing = YamlConfiguration.loadConfiguration(userFile);
            String declared = existing.getString("template-locale");
            if (SUPPORTED_LOCALES.contains(declared)) {
                templateLocale = declared;
            }
        }
        String resourcePath = templatePath(templateLocale, fileName);
        try (InputStream stream = plugin.getResource(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("JAR 内缺少 " + resourcePath);
            }
            YamlConfiguration defaults = read(stream);
            if (!userFile.isFile()) {
                return parser.apply(defaults);
            }
            YamlConfiguration user = YamlConfiguration.loadConfiguration(userFile);
            int changed = mergeDefaultValues(defaults, user);
            if (changed > 0) {
                user.save(userFile);
                plugin.getLogger().info(messages.get(
                        "plugin.ui-config-updated",
                        "file", fileName,
                        "count", Integer.toString(changed)
                ));
            }
            return parser.apply(user);
        } catch (Exception exception) {
            plugin.getLogger().warning(messages.get(
                    "plugin.ui-config-invalid",
                    "file", fileName,
                    "error", String.valueOf(exception.getMessage())
            ));
            return loadBundled(resourcePath, parser);
        }
    }

    /** 从 JAR 读取一份发布时已校验的模板。 */
    private <T> T loadBundled(String resourcePath, Function<YamlConfiguration, T> parser) {
        try (InputStream stream = plugin.getResource(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("JAR 内缺少 " + resourcePath);
            }
            return parser.apply(read(stream));
        } catch (Exception exception) {
            throw new IllegalStateException("无法加载内置 UI 模板 " + resourcePath, exception);
        }
    }

    /** 返回受支持的全局语言，非法配置回退到中文模板。 */
    private String configuredLocale() {
        String configured = plugin.getConfig().getString("language", "zh_CN");
        return SUPPORTED_LOCALES.contains(configured) ? configured : "zh_CN";
    }

    /** 拼接一份内置模板的资源路径。 */
    private String templatePath(String locale, String fileName) {
        return templatePathFor(locale, fileName);
    }

    /** 拼接一份内置模板的资源路径，供无插件实例的安装测试复用。 */
    private static String templatePathFor(String locale, String fileName) {
        return "templates/" + locale + "/" + fileName;
    }

    /** 合并未来版本新增的缺失值并推进 UI 版本，返回变更节点数。 */
    static int mergeDefaultValues(YamlConfiguration defaults, YamlConfiguration user) {
        int changed = copyMissingValues(defaults, user);
        ensureSectionsExist(defaults, user, "");

        int defaultVersion = defaults.getInt("ui-version", 1);
        if (user.getInt("ui-version", 0) < defaultVersion) {
            user.set("ui-version", defaultVersion);
            changed++;
        }
        return changed;
    }

    /** 把默认布局中缺少的叶子值复制到用户布局并返回数量。 */
    static int copyMissingValues(YamlConfiguration defaults, YamlConfiguration user) {
        int added = 0;
        for (String key : defaults.getKeys(true)) {
            if (!defaults.isConfigurationSection(key) && !user.contains(key)) {
                user.set(key, defaults.get(key));
                added++;
            }
        }
        return added;
    }

    /** 递归创建默认布局中存在但用户文件缺少的空配置节。 */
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

    /** 使用 UTF-8 从资源流读取 YAML。 */
    private YamlConfiguration read(InputStream stream) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    /** 保存一次加载得到的熔炉、主菜单、升级菜单和外部安装状态。 */
    public record LoadedUi(
            FurnaceUiLayout furnace,
            NavigationUiLayout main,
            NavigationUiLayout upgrade,
            boolean installed
    ) {
    }

    /** 返回模板安装是否成功、复制数量和错误原因。 */
    public record InstallResult(boolean success, int copied, String locale, String error) {
    }
}
