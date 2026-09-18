package org.katacr.kafurnace.platform;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** 在 Bukkit 主线程调度器与 Folia 区域调度器之间选择安全执行上下文。 */
public final class KaFurnaceScheduler {
    private static final String FOLIA_SERVER_CLASS = "io.papermc.paper.threadedregions.RegionizedServer";
    private static final String FOLIA_ADAPTER_CLASS =
            "org.katacr.kafurnace.platform.FoliaSchedulerPlatformAdapter";

    private final Plugin plugin;
    private final FoliaSchedulerAdapter folia;

    /** 检测当前服务端并初始化对应调度实现。 */
    public KaFurnaceScheduler(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.folia = loadFoliaAdapter();
    }

    /** 返回当前是否正在使用 Folia 区域调度器。 */
    public boolean isFolia() {
        return folia != null;
    }

    /** 在全局执行上下文按 Tick 周期运行任务。 */
    public TaskHandle runGlobalTimer(long delayTicks, long periodTicks, Runnable task) {
        long safeDelay = Math.max(1L, delayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        if (folia != null) {
            return folia.runGlobalTimer(plugin, safeDelay, safePeriod, task);
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimer(plugin, task, safeDelay, safePeriod);
        return new TaskHandle(bukkitTask::cancel);
    }

    /** 在全局执行上下文运行一次操作，供 Folia 安全派发控制台命令。 */
    public TaskHandle runGlobal(Runnable task) {
        Objects.requireNonNull(task, "task");
        if (folia != null) {
            return folia.runGlobal(plugin, task);
        }
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return TaskHandle.NOOP;
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTask(plugin, task);
        return new TaskHandle(bukkitTask::cancel);
    }

    /** 在异步线程运行一次不触碰 Bukkit 世界/库存的操作，例如数据库写回。 */
    public void runAsync(Runnable task) {
        Objects.requireNonNull(task, "task");
        if (folia != null) {
            folia.runAsync(plugin, task);
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    /** 在指定玩家的实体线程运行一次操作，玩家已离线时执行 retired 回调。 */
    public TaskHandle runPlayer(Player player, Runnable task, Runnable retired) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(task, "task");
        Runnable safeRetired = retired == null ? () -> {
        } : retired;
        if (isPlayerThread(player)) {
            if (player.isOnline()) {
                task.run();
            } else {
                safeRetired.run();
            }
            return TaskHandle.NOOP;
        }
        if (folia != null) {
            return folia.runPlayer(plugin, player, task, safeRetired);
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                task.run();
            } else {
                safeRetired.run();
            }
        });
        return new TaskHandle(bukkitTask::cancel);
    }

    /** 按 UUID 查找在线玩家并在其实体线程执行操作。 */
    public TaskHandle runPlayer(UUID playerId, Consumer<Player> task, Runnable retired) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null) {
            if (retired != null) {
                retired.run();
            }
            return TaskHandle.NOOP;
        }
        return runPlayer(player, () -> task.accept(player), retired);
    }

    /** 在指定玩家的实体线程按 Tick 周期运行操作。 */
    public TaskHandle runPlayerTimer(
            Player player,
            long delayTicks,
            long periodTicks,
            Runnable task,
            Runnable retired
    ) {
        long safeDelay = Math.max(1L, delayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        if (folia != null) {
            return folia.runPlayerTimer(
                    plugin,
                    player,
                    safeDelay,
                    safePeriod,
                    task,
                    retired == null ? () -> {
                    } : retired
            );
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                task,
                safeDelay,
                safePeriod
        );
        return new TaskHandle(bukkitTask::cancel);
    }

    /** 判断当前线程是否可以直接访问指定玩家及其库存。 */
    private boolean isPlayerThread(Player player) {
        return folia != null ? folia.isPlayerThread(player) : Bukkit.isPrimaryThread();
    }

    /** 仅在确认运行于 Folia 后加载包含 Folia 静态链接的专用适配器。 */
    private FoliaSchedulerAdapter loadFoliaAdapter() {
        try {
            Class.forName(FOLIA_SERVER_CLASS, false, plugin.getClass().getClassLoader());
        } catch (ClassNotFoundException exception) {
            return null;
        }
        try {
            return (FoliaSchedulerAdapter) Class.forName(
                    FOLIA_ADAPTER_CLASS,
                    true,
                    plugin.getClass().getClassLoader()
            ).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError exception) {
            throw new IllegalStateException("检测到 Folia，但无法初始化 KaFurnace Folia 调度适配器", exception);
        }
    }
}
