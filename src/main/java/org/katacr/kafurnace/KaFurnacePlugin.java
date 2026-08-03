package org.katacr.kafurnace;

import java.io.File;
import java.util.Objects;
import net.byteflux.libby.BukkitLibraryManager;
import net.byteflux.libby.Library;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.katacr.kafurnace.command.KaFurnaceCommand;
import org.katacr.kafurnace.config.ConfigUpdateService;
import org.katacr.kafurnace.fuel.VanillaFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.inventory.FurnaceInventoryController;
import org.katacr.kafurnace.inventory.FurnaceListener;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.recipe.BukkitFurnaceRecipeResolver;
import org.katacr.kafurnace.render.PropertyFurnaceRenderer;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.storage.SqliteFurnaceRepository;

/** 初始化并管理第一版个人虚拟熔炉 DEMO 的完整生命周期。 */
public final class KaFurnacePlugin extends JavaPlugin {
    private FurnaceService furnaces;
    private FurnaceInventoryController inventories;
    private MessageService messages;
    private BukkitTask engineTask;
    private BukkitTask checkpointTask;

    /** 在插件启用前通过 Libby 下载并挂载 SQLite JDBC 运行时依赖。 */
    @Override
    public void onLoad() {
        saveDefaultConfig();
        messages = new MessageService(this);
        messages.initialize();
        if (new ConfigUpdateService(this, messages).updateIfNeeded()) {
            reloadConfig();
            messages.initialize();
        }

        File librariesDirectory = new File(getDataFolder().getParentFile().getParentFile(), "libraries");
        if (!librariesDirectory.isDirectory() && !librariesDirectory.mkdirs()) {
            throw new IllegalStateException("无法创建依赖库目录: " + librariesDirectory.getAbsolutePath());
        }
        BukkitLibraryManager libraryManager = new BukkitLibraryManager(this, librariesDirectory.getAbsolutePath());
        libraryManager.addMavenCentral();
        libraryManager.addRepository("https://maven.aliyun.com/repository/public");
        Library sqlite = Library.builder()
                .groupId("org{}xerial")
                .artifactId("sqlite-jdbc")
                .version("3.42.0.0")
                .build();
        getLogger().info(messages.get("plugin.dependency-check"));
        libraryManager.loadLibrary(sqlite);
    }

    /** 建立配方、燃料、SQLite、GUI、命令和后台绝对时间调度。 */
    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!getDataFolder().isDirectory() && !getDataFolder().mkdirs()) {
            throw new IllegalStateException("无法创建插件数据目录: " + getDataFolder());
        }

        BukkitFurnaceRecipeResolver recipes = new BukkitFurnaceRecipeResolver();
        VanillaFuelRegistry fuels = new VanillaFuelRegistry();
        SqliteFurnaceRepository repository = new SqliteFurnaceRepository(
                new File(getDataFolder(), "furnaces.db").toPath(),
                getLogger()
        );
        FurnaceEngine engine = new FurnaceEngine(
                recipes,
                fuels,
                Math.max(1, getConfig().getInt("max-settlements-per-advance", 64))
        );
        long loadedAt = System.currentTimeMillis();
        furnaces = new FurnaceService(engine, repository, loadedAt);
        furnaces.advanceAll(loadedAt, playerId -> Bukkit.getPlayer(playerId) != null);
        inventories = new FurnaceInventoryController(
                furnaces,
                recipes,
                fuels,
                new PropertyFurnaceRenderer(getLogger(), messages),
                messages
        );

        Bukkit.getPluginManager().registerEvents(new FurnaceListener(inventories, furnaces), this);
        PluginCommand command = Objects.requireNonNull(getCommand("kafurnace"), "plugin.yml 缺少 kafurnace 命令");
        command.setExecutor(new KaFurnaceCommand(inventories, messages));
        scheduleEngine();
        scheduleCheckpoint();

        if (getConfig().getBoolean("offline-processing", false)) {
            getLogger().warning(messages.get("plugin.offline-processing-ignored"));
        }
        getLogger().info(messages.get("plugin.enabled", "count", Integer.toString(recipes.size())));
    }

    /** 停止任务、关闭虚拟界面，并等待全部 SQLite 快照写入完成。 */
    @Override
    public void onDisable() {
        cancel(engineTask);
        cancel(checkpointTask);
        if (inventories != null) {
            inventories.closeAll();
        }
        if (furnaces != null) {
            furnaces.pauseAll(System.currentTimeMillis(), playerId -> Bukkit.getPlayer(playerId) != null);
            furnaces.close();
        }
        engineTask = null;
        checkpointTask = null;
        inventories = null;
        furnaces = null;
    }

    /** 按配置周期触发引擎，但把真实经过时间交给墙上时钟计算。 */
    private void scheduleEngine() {
        long interval = Math.max(1L, getConfig().getLong("engine-interval-ticks", 5L));
        engineTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            long now = System.currentTimeMillis();
            furnaces.advanceAll(now, playerId -> Bukkit.getPlayer(playerId) != null)
                    .forEach(inventories::refresh);
        }, interval, interval);
    }

    /** 周期性排入完整快照，缩短异常关服时可能丢失的状态窗口。 */
    private void scheduleCheckpoint() {
        long seconds = Math.max(1L, getConfig().getLong("checkpoint-seconds", 30L));
        checkpointTask = Bukkit.getScheduler().runTaskTimer(
                this,
                furnaces::checkpoint,
                seconds * 20L,
                seconds * 20L
        );
    }

    /** 取消仍然存在的单个 Bukkit 调度任务。 */
    private void cancel(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
