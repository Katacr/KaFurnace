package org.katacr.kafurnace.inventory;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.katacr.kafurnace.service.FurnaceService;

/** 将 Bukkit 库存和玩家生命周期事件转发给虚拟熔炉服务。 */
public final class FurnaceListener implements Listener {
    private final FurnaceInventoryController inventories;
    private final FurnaceService furnaces;

    /** 创建负责 GUI 事务、上线恢复和离线暂停的事件监听器。 */
    public FurnaceListener(FurnaceInventoryController inventories, FurnaceService furnaces) {
        this.inventories = inventories;
        this.furnaces = furnaces;
    }

    /** 在其他插件处理前接管 KaFurnace 顶部库存的点击事务。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        inventories.handleClick(event);
    }

    /** 阻止拖拽操作绕过虚拟顶部槽位的显式事务。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        inventories.handleDrag(event);
    }

    /** 在原版熔炉视图关闭时清理该玩家的会话引用。 */
    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            inventories.handleClose(player, event.getInventory());
        }
    }

    /** 玩家退出时先结算到当前绝对时间，再进入离线暂停状态。 */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        furnaces.pause(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    /** 玩家上线时重设时间基线，避免把离线时间计入 DEMO 熔炼。 */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        furnaces.resume(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }
}
