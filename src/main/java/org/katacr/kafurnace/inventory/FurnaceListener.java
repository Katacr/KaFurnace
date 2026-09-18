package org.katacr.kafurnace.inventory;

import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.katacr.kafurnace.platform.KaFurnaceScheduler;
import org.katacr.kafurnace.service.FurnaceService;

/** 将 Bukkit 库存和玩家生命周期事件转发给虚拟熔炉服务。 */
public final class FurnaceListener implements Listener {
    private final FurnaceInventoryController inventories;
    private final FurnaceNavigationController navigation;
    private final FurnaceService furnaces;
    private final Set<UUID> onlineOwners;
    private final KaFurnaceScheduler scheduler;

    /** 创建负责 GUI 事务、上线恢复和离线暂停的事件监听器。 */
    public FurnaceListener(
            FurnaceInventoryController inventories,
            FurnaceNavigationController navigation,
            FurnaceService furnaces,
            Set<UUID> onlineOwners,
            KaFurnaceScheduler scheduler
    ) {
        this.inventories = inventories;
        this.navigation = navigation;
        this.furnaces = furnaces;
        this.onlineOwners = onlineOwners;
        this.scheduler = scheduler;
    }

    /** 在普通监听器之后接管 KaFurnace 自己的视图，包括此前已取消的点击。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!navigation.handleClick(event)) {
            inventories.handleClick(event);
        }
    }

    /** 阻止已取消或未取消的拖拽操作绕过虚拟顶部槽位事务。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!navigation.handleDrag(event)) {
            inventories.handleDrag(event);
        }
    }

    /** 在箱子熔炉视图关闭时清理该玩家的会话引用。 */
    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            navigation.handleClose(event);
            inventories.handleClose(player, event.getInventory());
        }
    }

    /** 玩家退出时结算到当前绝对时间：跨服模式阻塞写回并释放，单服模式异步提交。 */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID ownerId = event.getPlayer().getUniqueId();
        onlineOwners.remove(ownerId);
        long now = System.currentTimeMillis();
        if (furnaces.isCrossServer()) {
            scheduler.runAsync(() -> {
                try {
                    furnaces.releaseOwner(ownerId, now);
                } catch (RuntimeException exception) {
                    Bukkit.getLogger().log(
                            Level.WARNING,
                            "KaFurnace 跨服退出写回失败，保留内存状态等待检查点重试 owner=" + ownerId,
                            exception
                    );
                }
            });
        } else {
            furnaces.pause(ownerId, now);
            furnaces.persistOwner(ownerId);
        }
        furnaces.list(ownerId).forEach(inventories::refresh);
    }

    /** 玩家上线时按需加载其数据、重设时间基线，避免把离线时间计入当前熔炼。 */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        UUID ownerId = event.getPlayer().getUniqueId();
        onlineOwners.add(ownerId);
        long now = System.currentTimeMillis();
        furnaces.loadOwner(ownerId, now, true);
        furnaces.resume(ownerId, now);
        furnaces.list(ownerId).forEach(inventories::refresh);
    }
}
