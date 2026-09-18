package org.katacr.kafurnace;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.byteflux.libby.BukkitLibraryManager;
import net.byteflux.libby.Library;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.katacr.kafurnace.command.KaFurnaceCommand;
import org.katacr.kafurnace.config.ConfigUpdateService;
import org.katacr.kafurnace.config.FurnaceUiConfigService;
import org.katacr.kafurnace.config.FurnaceUiConfigService.InstallResult;
import org.katacr.kafurnace.config.FurnaceUiConfigService.LoadedUi;
import org.katacr.kafurnace.config.UpgradeConfigService;
import org.katacr.kafurnace.economy.PaymentService;
import org.katacr.kafurnace.fuel.VanillaFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.inventory.FurnaceInventoryController;
import org.katacr.kafurnace.inventory.FurnaceListener;
import org.katacr.kafurnace.inventory.FurnaceNavigationController;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.papi.PapiIntegration;
import org.katacr.kafurnace.permission.FurnacePermissionService;
import org.katacr.kafurnace.recipe.BukkitFurnaceRecipeResolver;
import org.katacr.kafurnace.render.ChestFurnaceRenderer;
import org.katacr.kafurnace.render.NavigationMenuRenderer;
import org.katacr.kafurnace.render.UiTextResolver;
import org.katacr.kafurnace.render.UiVariableFormatter;
import org.katacr.kafurnace.platform.KaFurnaceScheduler;
import org.katacr.kafurnace.platform.TaskHandle;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.storage.SqliteFurnaceRepository;
import org.katacr.kafurnace.storage.FurnaceRepository;
import org.katacr.kafurnace.storage.MySqlFurnaceRepository;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService;

/** 初始化并管理 KaFurnace 多熔炉系统的完整生命周期。 */
public final class KaFurnacePlugin extends JavaPlugin {
    private static final String SQLITE_JDBC_CHECKSUM =
            "UxdNdgh7tzzCnbnAJ2b7kh/X/GUveVLzYJ4AGOPdXe0=";
    private static final String MYSQL_JDBC_CHECKSUM =
            "13lih30BB3fP+ZcBXakO5onw9Lt2hINA4UiPK4MzKvU=";
    private static final String DEFAULT_MYSQL_PARAMETERS =
            "?sslMode=VERIFY_IDENTITY&serverTimezone=UTC&useUnicode=true"
                    + "&characterEncoding=UTF-8&connectTimeout=3000&socketTimeout=5000";
    private FurnaceService furnaces;
    private FurnaceFuelRegistry fuels;
    private FurnaceInventoryController inventories;
    private FurnaceNavigationController navigation;
    private MessageService messages;
    private FurnaceUiConfigService uiConfigs;
    private UpgradeConfigService upgradeConfigs;
    private UpgradeTransactionService upgradeTransactions;
    private KaFurnaceScheduler scheduler;
    private TaskHandle engineTask;
    private TaskHandle checkpointTask;
    private String activeDatabaseType;
    private boolean activeCrossServer;
    private PapiIntegration papiIntegration;
    private UiTextResolver uiTextResolver;
    private UiVariableFormatter variableFormatter;
    private final Set<UUID> onlineOwners = ConcurrentHashMap.newKeySet();

    /** 在插件启用前根据配置通过 Libby 下载并挂载所选 JDBC 运行时依赖。 */
    @Override
    public void onLoad() {
        saveDefaultConfig();
        messages = new MessageService(this);
        messages.initialize();
        if (new ConfigUpdateService(this, messages).updateIfNeeded()) {
            reloadConfig();
            messages.initialize();
        }
        upgradeConfigs = new UpgradeConfigService(this, messages);
        upgradeConfigs.initialize();

        File librariesDirectory = new File(getDataFolder().getParentFile().getParentFile(), "libraries");
        if (!librariesDirectory.isDirectory() && !librariesDirectory.mkdirs()) {
            throw new IllegalStateException("无法创建依赖库目录: " + librariesDirectory.getAbsolutePath());
        }
        BukkitLibraryManager libraryManager = new BukkitLibraryManager(this, librariesDirectory.getAbsolutePath());
        libraryManager.addMavenCentral();
        libraryManager.addRepository("https://maven.aliyun.com/repository/public");
        String databaseType = configuredDatabaseType();
        getLogger().info(messages.get("plugin.dependency-check", "type", databaseType.toUpperCase(Locale.ROOT)));
        libraryManager.loadLibrary(databaseLibrary(databaseType));
    }

    /** 建立配方、燃料、所选数据库、GUI、命令和后台绝对时间调度。 */
    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!getDataFolder().isDirectory() && !getDataFolder().mkdirs()) {
            throw new IllegalStateException("无法创建插件数据目录: " + getDataFolder());
        }

        scheduler = new KaFurnaceScheduler(this);
        onlineOwners.clear();
        Bukkit.getOnlinePlayers().forEach(player -> onlineOwners.add(player.getUniqueId()));

        BukkitFurnaceRecipeResolver recipes = new BukkitFurnaceRecipeResolver();
        fuels = new VanillaFuelRegistry();
        activeDatabaseType = configuredDatabaseType();
        FurnaceRepository repository = createRepository(activeDatabaseType);
        try {
            FurnaceEngine engine = new FurnaceEngine(
                    recipes,
                    fuels,
                    Math.max(1, getConfig().getInt("max-settlements-per-advance", 64)),
                    upgradeConfigs
            );
            long loadedAt = System.currentTimeMillis();
            int initialFurnaceCount = configuredInitialFurnaceCount();
            activeCrossServer = configuredCrossServerEnabled();
            furnaces = new FurnaceService(
                    engine, repository, loadedAt, FurnaceService.ABSOLUTE_MAX_FURNACES, activeCrossServer
            );
            if (activeCrossServer) {
                getLogger().info(messages.get("plugin.cross-server-enabled"));
            }
            upgradeTransactions = new UpgradeTransactionService(
                    furnaces,
                    upgradeConfigs,
                    new PaymentService(getLogger()),
                    getLogger()
            );
            furnaces.advanceAll(loadedAt, onlineOwners::contains);
            if (activeCrossServer) {
                for (UUID ownerId : Set.copyOf(onlineOwners)) {
                    furnaces.loadOwner(ownerId, loadedAt, true);
                    furnaces.resume(ownerId, loadedAt);
                }
            }
            variableFormatter = UiVariableFormatter.from(messages, getConfig());
            uiTextResolver = initializePlaceholderApi(fuels);
            uiConfigs = new FurnaceUiConfigService(this, messages);
            LoadedUi loadedUi = uiConfigs.loadBundle();
            inventories = new FurnaceInventoryController(
                    furnaces,
                    recipes,
                    fuels,
                    new ChestFurnaceRenderer(
                            messages, loadedUi.furnace(), uiTextResolver, fuels, upgradeConfigs,
                            variableFormatter
                    ),
                    messages,
                    getLogger(),
                    scheduler,
                    onlineOwners::contains
            );
            navigation = new FurnaceNavigationController(
                    furnaces,
                    inventories,
                    new NavigationMenuRenderer(
                            messages, loadedUi.main(), loadedUi.upgrade(), uiTextResolver, fuels,
                            upgradeConfigs, upgradeTransactions, variableFormatter
                    ),
                    messages,
                    scheduler,
                    upgradeTransactions,
                    new FurnacePermissionService(),
                    initialFurnaceCount
            );
            inventories.setUpgradeOpener(navigation::openUpgrade);

            Bukkit.getPluginManager().registerEvents(
                    new FurnaceListener(inventories, navigation, furnaces, onlineOwners, scheduler),
                    this
            );
            PluginCommand command = Objects.requireNonNull(
                    getCommand("kafurnace"), "plugin.yml 缺少 kafurnace 命令"
            );
            KaFurnaceCommand executor = new KaFurnaceCommand(
                    this, navigation, messages, upgradeTransactions
            );
            command.setExecutor(executor);
            command.setTabCompleter(executor);
            scheduleEngine();
            scheduleCheckpoint();

            getLogger().info(messages.get(
                    "plugin.scheduler",
                    "platform", scheduler.isFolia() ? "Folia" : "Bukkit/Paper"
            ));
            getLogger().info(messages.get("plugin.enabled", "count", Integer.toString(recipes.size())));
        } catch (RuntimeException | Error exception) {
            cleanupFailedEnable(repository);
            throw exception;
        }
    }

    /** 停止任务、关闭虚拟界面，并等待所选数据库的全部快照写入完成。 */
    @Override
    public void onDisable() {
        cancel(engineTask);
        cancel(checkpointTask);
        unregisterPlaceholderApi();
        try {
            closeMenusForDisable();
        } catch (RuntimeException exception) {
            getLogger().log(java.util.logging.Level.WARNING, "关闭 KaFurnace 菜单失败", exception);
        }
        if (furnaces != null) {
            try {
                furnaces.pauseAll(System.currentTimeMillis(), onlineOwners::contains);
            } catch (RuntimeException exception) {
                getLogger().log(java.util.logging.Level.SEVERE, "暂停 KaFurnace 状态失败", exception);
            }
            try {
                furnaces.close();
            } catch (RuntimeException exception) {
                getLogger().log(java.util.logging.Level.SEVERE, "刷新并关闭 KaFurnace 数据库失败", exception);
            }
        }
        clearRuntimeReferences();
    }

    /** 返回三份外部 UI 文件是否已经全部初始化。 */
    public synchronized boolean isUiInstalled() {
        return uiConfigs != null && uiConfigs.isInstalled();
    }

    /** 按管理员选择的语言安装缺失 UI 文件，不覆盖已有文件。 */
    public synchronized InstallResult installUi(String locale) {
        return uiConfigs.install(locale);
    }

    /** 返回当前全局消息语言。 */
    public synchronized String currentLanguage() {
        return getConfig().getString("language", "zh_CN");
    }

    /** 保存新的全局消息语言并重载运行时。 */
    public synchronized boolean setLanguage(String locale) {
        if (!locale.equals("zh_CN") && !locale.equals("en_US")) {
            return false;
        }
        getConfig().set("language", locale);
        saveConfig();
        return reloadRuntime();
    }

    /** 原子切换到重新加载的配置、语言和 UI 渲染器。 */
    public synchronized boolean reloadRuntime() {
        try {
            reloadConfig();
            messages.initialize();
            int reloadedInitialFurnaceCount = configuredInitialFurnaceCount();
            upgradeConfigs.reload();
            String configuredType = configuredDatabaseType();
            if (activeDatabaseType != null && !activeDatabaseType.equals(configuredType)) {
                getLogger().warning(messages.get("plugin.database-restart-required"));
            }
            if (activeCrossServer != configuredCrossServerEnabled()) {
                getLogger().warning(messages.get("plugin.cross-server-restart-required"));
            }
            UiVariableFormatter reloadedVariableFormatter = UiVariableFormatter.from(messages, getConfig());
            LoadedUi loadedUi = uiConfigs.loadBundle();
            inventories.reloadRenderer(new ChestFurnaceRenderer(
                    messages, loadedUi.furnace(), uiTextResolver, fuels, upgradeConfigs,
                    reloadedVariableFormatter
            ));
            navigation.reloadRenderer(new NavigationMenuRenderer(
                    messages, loadedUi.main(), loadedUi.upgrade(), uiTextResolver, fuels,
                    upgradeConfigs, upgradeTransactions, reloadedVariableFormatter
            ));
            navigation.updateInitialFurnaceCount(reloadedInitialFurnaceCount);
            variableFormatter = reloadedVariableFormatter;
            if (papiIntegration != null) {
                papiIntegration.updateVariableFormatter(reloadedVariableFormatter);
            }
            cancel(engineTask);
            cancel(checkpointTask);
            scheduleEngine();
            scheduleCheckpoint();
            return true;
        } catch (Exception exception) {
            getLogger().log(java.util.logging.Level.SEVERE, "重载 KaFurnace 失败", exception);
            return false;
        }
    }

    /** 按配置周期触发引擎，但把真实经过时间交给墙上时钟计算。 */
    private void scheduleEngine() {
        long interval = Math.max(1L, getConfig().getLong("engine-interval-ticks", 5L));
        engineTask = scheduler.runGlobalTimer(interval, interval, () -> {
            long now = System.currentTimeMillis();
            furnaces.advanceAll(now, onlineOwners::contains).forEach(snapshot -> {
                inventories.refresh(snapshot);
                scheduler.runPlayer(
                        snapshot.ownerId(),
                        player -> navigation.refresh(snapshot),
                        null
                );
            });
            for (UUID ownerId : Set.copyOf(onlineOwners)) {
                scheduler.runPlayer(ownerId, inventories::processOnlineAbilities, null);
            }
        });
    }

    /** 周期性排入完整快照，缩短异常关服时可能丢失的状态窗口。 */
    private void scheduleCheckpoint() {
        long seconds = Math.max(1L, getConfig().getLong("checkpoint-seconds", 30L));
        checkpointTask = scheduler.runGlobalTimer(
                seconds * 20L,
                seconds * 20L,
                furnaces::checkpoint
        );
    }

    /** 取消仍然存在的跨平台调度任务。 */
    private void cancel(TaskHandle task) {
        if (task != null) {
            task.cancel();
        }
    }

    /** 返回配置中的受支持数据库类型，未知值会阻止带歧义的启动或重载。 */
    private String configuredDatabaseType() {
        String type = getConfig().getString("database.type", "sqlite");
        String normalized = type == null ? "sqlite" : type.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals("sqlite") && !normalized.equals("mysql")) {
            throw new IllegalArgumentException("database.type 只支持 sqlite 或 mysql: " + normalized);
        }
        return normalized;
    }

    /** 读取跨服同步开关；仅在插件启动时决定加载模式。 */
    private boolean configuredCrossServerEnabled() {
        return getConfig().getBoolean("cross-server.enabled", false);
    }

    /** 严格读取玩家免费初始熔炉数量，拒绝小数和超出系统边界的值。 */
    private int configuredInitialFurnaceCount() {
        Object configured = getConfig().get("initial-furnace-count", 1);
        if (!(configured instanceof Number number)) {
            throw new IllegalArgumentException("initial-furnace-count 必须是 0 到 10 的整数");
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)
                || value != Math.rint(value)
                || value < 0.0D
                || value > FurnaceService.ABSOLUTE_MAX_FURNACES) {
            throw new IllegalArgumentException("initial-furnace-count 必须是 0 到 10 的整数");
        }
        return (int) value;
    }

    /** 返回所选数据库对应的 Libby 运行时依赖描述。 */
    private Library databaseLibrary(String databaseType) {
        if (databaseType.equals("mysql")) {
            return Library.builder()
                    .groupId("com{}mysql")
                    .artifactId("mysql-connector-j")
                    .version("8.4.0")
                    .checksum(MYSQL_JDBC_CHECKSUM)
                    .build();
        }
        return Library.builder()
                .groupId("org{}xerial")
                .artifactId("sqlite-jdbc")
                .version("3.42.0.0")
                .checksum(SQLITE_JDBC_CHECKSUM)
                .build();
    }

    /** 检测并注册可选 PAPI 扩展，同时返回对应的 UI 文本解析器。 */
    private UiTextResolver initializePlaceholderApi(FurnaceFuelRegistry fuels) {
        UiTextResolver fallback = UiTextResolver.withoutPlayerPlaceholders();
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return fallback;
        }
        try {
            papiIntegration = PapiIntegration.register(
                    getDescription().getVersion(), furnaces, fuels, upgradeConfigs, variableFormatter
            );
            if (papiIntegration == null) {
                getLogger().warning(messages.get("plugin.placeholderapi-registration-failed"));
                return fallback;
            }
            getLogger().info(messages.get("plugin.placeholderapi-enabled"));
            return papiIntegration.textResolver();
        } catch (RuntimeException | LinkageError exception) {
            papiIntegration = null;
            getLogger().log(
                    java.util.logging.Level.WARNING,
                    messages.get("plugin.placeholderapi-registration-failed"),
                    exception
            );
            return fallback;
        }
    }

    /** 注销可选 PAPI 扩展并清除其领域服务引用。 */
    private void unregisterPlaceholderApi() {
        if (papiIntegration == null) {
            return;
        }
        try {
            papiIntegration.unregister();
        } catch (RuntimeException | LinkageError exception) {
            getLogger().log(java.util.logging.Level.WARNING, "注销 PlaceholderAPI 扩展失败", exception);
        } finally {
            papiIntegration = null;
        }
    }

    /** 按当前配置创建 SQLite 或 MySQL 仓库；数据库切换只在完整启动时发生。 */
    private FurnaceRepository createRepository(String databaseType) {
        int writeQueueCapacity = Math.max(
                1,
                getConfig().getInt("database.write_queue_capacity", 256)
        );
        if (databaseType.equals("mysql")) {
            return new MySqlFurnaceRepository(
                    getConfig().getString("database.mysql.host", "localhost"),
                    getConfig().getInt("database.mysql.port", 3306),
                    getConfig().getString("database.mysql.database", "kafurnace"),
                    getConfig().getString("database.mysql.username", "kafurnace"),
                    getConfig().getString("database.mysql.password", ""),
                    getConfig().getString("database.mysql.params", DEFAULT_MYSQL_PARAMETERS),
                    getLogger(),
                    writeQueueCapacity
            );
        }

        String fileName = getConfig().getString("database.sqlite.file_name", "furnaces.db");
        Path dataDirectory = getDataFolder().toPath().toAbsolutePath().normalize();
        Path databaseFile = dataDirectory.resolve(fileName == null ? "furnaces.db" : fileName).normalize();
        if (!databaseFile.startsWith(dataDirectory)) {
            throw new IllegalArgumentException("SQLite 文件必须位于 KaFurnace 数据目录内");
        }
        return new SqliteFurnaceRepository(databaseFile, getLogger(), writeQueueCapacity);
    }

    /** Folia 停用时只清理会话，其他平台在当前主线程直接关闭菜单。 */
    private void closeMenusForDisable() {
        boolean foliaDisable = scheduler != null && scheduler.isFolia();
        if (inventories != null) {
            if (foliaDisable) {
                inventories.discardAllForDisable();
            } else {
                inventories.closeAll();
            }
        }
        if (navigation != null) {
            if (foliaDisable) {
                navigation.discardAllForDisable();
            } else {
                navigation.closeAll();
            }
        }
    }

    /** 启用中途失败时关闭已创建的服务或尚未交给服务的仓库。 */
    private void cleanupFailedEnable(FurnaceRepository repository) {
        cancel(engineTask);
        cancel(checkpointTask);
        unregisterPlaceholderApi();
        try {
            if (inventories != null) {
                inventories.discardAllForDisable();
            }
            if (navigation != null) {
                navigation.discardAllForDisable();
            }
            if (furnaces != null) {
                furnaces.close();
            } else {
                repository.close();
            }
        } catch (RuntimeException cleanupFailure) {
            getLogger().log(java.util.logging.Level.SEVERE, "清理 KaFurnace 启用失败资源时出错", cleanupFailure);
        } finally {
            clearRuntimeReferences();
        }
    }

    /** 清空一次运行生命周期持有的任务、控制器和在线玩家引用。 */
    private void clearRuntimeReferences() {
        onlineOwners.clear();
        engineTask = null;
        checkpointTask = null;
        inventories = null;
        navigation = null;
        uiConfigs = null;
        upgradeTransactions = null;
        furnaces = null;
        fuels = null;
        scheduler = null;
        activeDatabaseType = null;
        activeCrossServer = false;
        papiIntegration = null;
        uiTextResolver = null;
    }
}
