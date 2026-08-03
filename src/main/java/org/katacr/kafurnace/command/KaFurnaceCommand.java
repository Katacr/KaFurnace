package org.katacr.kafurnace.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.katacr.kafurnace.inventory.FurnaceInventoryController;
import org.katacr.kafurnace.i18n.MessageService;

/** 实现打开玩家个人虚拟熔炉的 DEMO 命令。 */
public final class KaFurnaceCommand implements CommandExecutor {
    private final FurnaceInventoryController inventories;
    private final MessageService messages;

    /** 创建使用指定 GUI 控制器的命令处理器。 */
    public KaFurnaceCommand(FurnaceInventoryController inventories, MessageService messages) {
        this.inventories = inventories;
        this.messages = messages;
    }

    /** 仅允许玩家执行命令并打开其个人虚拟熔炉。 */
    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.colored("command.player-only"));
            return true;
        }
        inventories.open(player);
        return true;
    }
}
