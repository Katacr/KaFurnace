package org.katacr.kafurnace.inventory;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.katacr.kafurnace.platform.KaFurnaceScheduler;

/** 按配置顺序执行普通 UI 按钮的关闭、玩家命令和控制台命令动作。 */
final class UiActionExecutor {
    private final KaFurnaceScheduler scheduler;

    /** 保存可为空的调度器；纯单元测试环境允许直接执行控制台动作。 */
    UiActionExecutor(KaFurnaceScheduler scheduler) {
        this.scheduler = scheduler;
    }

    /** 执行已经完成内置变量和 PAPI 替换的动作列表。 */
    void execute(Player player, List<String> actions) {
        Objects.requireNonNull(player, "player");
        for (String action : actions) {
            if (action.equalsIgnoreCase("close")) {
                player.closeInventory();
                continue;
            }
            int separator = action.indexOf(':');
            String type = action.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            String command = withoutLeadingSlash(action.substring(separator + 1).trim());
            if (type.equals("command")) {
                player.performCommand(command);
            } else if (type.equals("console")) {
                Runnable dispatch = () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                if (scheduler == null) {
                    dispatch.run();
                } else {
                    scheduler.runGlobal(dispatch);
                }
            }
        }
    }

    /** 兼容管理员在配置命令前书写一个斜杠。 */
    private String withoutLeadingSlash(String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }
}
