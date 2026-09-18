package org.katacr.kafurnace.platform;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

/** 使用官方 GlobalRegionScheduler 与 EntityScheduler 实现 Folia 调度。 */
public final class FoliaSchedulerPlatformAdapter implements FoliaSchedulerAdapter {
    /** 判断当前区域线程是否拥有指定玩家。 */
    @Override
    public boolean isPlayerThread(Player player) {
        return Bukkit.isOwnedByCurrentRegion(player);
    }

    /** 在全局区域线程运行固定周期任务。 */
    @Override
    public TaskHandle runGlobalTimer(
            Plugin plugin,
            long delayTicks,
            long periodTicks,
            Runnable task
    ) {
        ScheduledTask scheduled = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                plugin,
                ignored -> task.run(),
                delayTicks,
                periodTicks
        );
        return handle(scheduled);
    }

    /** 在全局区域线程运行一次任务。 */
    @Override
    public TaskHandle runGlobal(Plugin plugin, Runnable task) {
        ScheduledTask scheduled = Bukkit.getGlobalRegionScheduler().run(
                plugin,
                ignored -> task.run()
        );
        return handle(scheduled);
    }

    /** 在 Folia 异步线程运行一次不触碰实体/世界的任务。 */
    @Override
    public void runAsync(Plugin plugin, Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, ignored -> task.run());
    }

    /** 在玩家实体线程运行一次任务。 */
    @Override
    public TaskHandle runPlayer(Plugin plugin, Player player, Runnable task, Runnable retired) {
        try {
            ScheduledTask scheduled = player.getScheduler().run(
                    plugin,
                    ignored -> task.run(),
                    retired
            );
            return handle(scheduled, retired);
        } catch (IllegalPluginAccessException exception) {
            retired.run();
            return TaskHandle.NOOP;
        }
    }

    /** 在玩家实体线程运行固定周期任务。 */
    @Override
    public TaskHandle runPlayerTimer(
            Plugin plugin,
            Player player,
            long delayTicks,
            long periodTicks,
            Runnable task,
            Runnable retired
    ) {
        try {
            ScheduledTask scheduled = player.getScheduler().runAtFixedRate(
                    plugin,
                    ignored -> task.run(),
                    retired,
                    delayTicks,
                    periodTicks
            );
            return handle(scheduled, retired);
        } catch (IllegalPluginAccessException exception) {
            retired.run();
            return TaskHandle.NOOP;
        }
    }

    /** 把可为空的 Folia 任务转换为通用取消句柄。 */
    private TaskHandle handle(ScheduledTask task) {
        return task == null ? TaskHandle.NOOP : new TaskHandle(task::cancel);
    }

    /** 在实体调度器已经退休且不会回调时，由调用线程完成无 Bukkit 操作的清理。 */
    private TaskHandle handle(ScheduledTask task, Runnable retired) {
        if (task == null) {
            retired.run();
            return TaskHandle.NOOP;
        }
        return handle(task);
    }
}
