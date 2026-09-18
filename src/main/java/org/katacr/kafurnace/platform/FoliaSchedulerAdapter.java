package org.katacr.kafurnace.platform;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** 隔离 Folia API 类型，使 Spigot 1.16.5 只解析共享调度契约。 */
public interface FoliaSchedulerAdapter {
    /** 判断当前线程是否拥有指定玩家实体。 */
    boolean isPlayerThread(Player player);

    /** 在 Folia 全局区域线程按 Tick 周期运行任务。 */
    TaskHandle runGlobalTimer(Plugin plugin, long delayTicks, long periodTicks, Runnable task);

    /** 在 Folia 全局区域线程运行一次任务。 */
    TaskHandle runGlobal(Plugin plugin, Runnable task);

    /** 在 Folia 异步线程运行一次任务。 */
    void runAsync(Plugin plugin, Runnable task);

    /** 在指定玩家的实体线程运行一次任务。 */
    TaskHandle runPlayer(Plugin plugin, Player player, Runnable task, Runnable retired);

    /** 在指定玩家的实体线程按 Tick 周期运行任务。 */
    TaskHandle runPlayerTimer(
            Plugin plugin,
            Player player,
            long delayTicks,
            long periodTicks,
            Runnable task,
            Runnable retired
    );
}
