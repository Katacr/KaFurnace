package org.katacr.kafurnace.inventory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.platform.KaFurnaceScheduler;
import org.katacr.kafurnace.permission.FurnacePermissionService;
import org.katacr.kafurnace.render.NavigationMenuRenderer;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.service.FurnaceService.FurnaceTypeChange;
import org.katacr.kafurnace.storage.FurnacePersistenceException;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService.Result;

/** 控制熔炉列表、购买、直接升级入口和升级菜单返回流程。 */
public final class FurnaceNavigationController {
    private final FurnaceService furnaces;
    private final FurnaceInventoryController furnaceInventories;
    private final MessageService messages;
    private final KaFurnaceScheduler scheduler;
    private final UpgradeTransactionService upgrades;
    private final FurnacePermissionService permissions;
    private final UiActionExecutor actionExecutor;
    private final Map<UUID, InventoryHolder> sessions = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> closingSessions = ConcurrentHashMap.newKeySet();
    private volatile NavigationMenuRenderer renderer;
    private volatile int initialFurnaceCount;

    /** 创建连接多熔炉服务、详细熔炉视图和导航渲染器的控制器。 */
    public FurnaceNavigationController(
            FurnaceService furnaces,
            FurnaceInventoryController furnaceInventories,
            NavigationMenuRenderer renderer,
            MessageService messages,
            KaFurnaceScheduler scheduler,
            UpgradeTransactionService upgrades
    ) {
        this(
                furnaces, furnaceInventories, renderer, messages, scheduler, upgrades,
                new FurnacePermissionService(), 1
        );
    }

    /** 创建同时应用玩家数量与升级权限策略的导航控制器。 */
    public FurnaceNavigationController(
            FurnaceService furnaces,
            FurnaceInventoryController furnaceInventories,
            NavigationMenuRenderer renderer,
            MessageService messages,
            KaFurnaceScheduler scheduler,
            UpgradeTransactionService upgrades,
            FurnacePermissionService permissions
    ) {
        this(furnaces, furnaceInventories, renderer, messages, scheduler, upgrades, permissions, 1);
    }

    /** 创建同时应用玩家权限和可热重载初始熔炉数量的导航控制器。 */
    public FurnaceNavigationController(
            FurnaceService furnaces,
            FurnaceInventoryController furnaceInventories,
            NavigationMenuRenderer renderer,
            MessageService messages,
            KaFurnaceScheduler scheduler,
            UpgradeTransactionService upgrades,
            FurnacePermissionService permissions,
            int initialFurnaceCount
    ) {
        this.furnaces = furnaces;
        this.furnaceInventories = furnaceInventories;
        this.renderer = renderer;
        this.messages = messages;
        this.scheduler = scheduler;
        this.upgrades = upgrades;
        this.permissions = permissions;
        this.actionExecutor = new UiActionExecutor(scheduler);
        updateInitialFurnaceCount(initialFurnaceCount);
    }

    /** 创建不执行跨线程关闭的控制器，供纯单元测试使用。 */
    public FurnaceNavigationController(
            FurnaceService furnaces,
            FurnaceInventoryController furnaceInventories,
            NavigationMenuRenderer renderer,
            MessageService messages
    ) {
        this(furnaces, furnaceInventories, renderer, messages, null, null);
    }

    /** 按配置和玩家权限补足初始熔炉后打开玩家主菜单。 */
    public void openMain(Player player) {
        closingSessions.remove(player.getUniqueId());
        try {
            ensureInitialFurnaces(player);
        } catch (FurnacePersistenceException exception) {
            player.sendMessage(messages.colored("command.persistence-failed"));
            return;
        }
        List<FurnaceSnapshot> snapshots = furnaces.list(player.getUniqueId());
        MainMenuHolder holder = new MainMenuHolder(player.getUniqueId());
        Inventory inventory = Bukkit.createInventory(
                holder,
                renderer.mainSize(),
                renderer.mainTitle(player, snapshots.size(), permissions.maxFurnaces(player))
        );
        holder.attach(inventory);
        sessions.put(player.getUniqueId(), holder);
        renderMain(player, holder, snapshots);
        player.openInventory(inventory);
    }

    /** 按配置补足初始熔炉后，以稳定序号快捷打开玩家自己的熔炉。 */
    public DirectOpenResult openOwnedFurnace(Player player, int furnaceIndex) {
        try {
            ensureInitialFurnaces(player);
        } catch (FurnacePersistenceException exception) {
            return DirectOpenResult.PERSISTENCE_FAILED;
        }
        return openFurnace(player, player.getUniqueId(), furnaceIndex);
    }

    /** 更新后续菜单打开流程使用的免费初始熔炉数量。 */
    public void updateInitialFurnaceCount(int count) {
        if (count < 0 || count > FurnaceService.ABSOLUTE_MAX_FURNACES) {
            throw new IllegalArgumentException("initial furnace count must be between 0 and 10");
        }
        initialFurnaceCount = count;
    }

    /** 根据初始数量和玩家持有上限免费补足熔炉。 */
    private void ensureInitialFurnaces(Player player) {
        int count = Math.min(initialFurnaceCount, permissions.maxFurnaces(player));
        furnaces.ensureInitialFurnaces(player.getUniqueId(), count, System.currentTimeMillis());
    }

    /** 让授权查看者按所有者和稳定序号打开一座现有熔炉。 */
    public DirectOpenResult openFurnace(Player viewer, UUID ownerId, int furnaceIndex) {
        FurnaceSnapshot snapshot = furnaces.snapshotByIndex(ownerId, furnaceIndex).orElse(null);
        if (snapshot == null) {
            return DirectOpenResult.NOT_FOUND;
        }
        sessions.remove(viewer.getUniqueId());
        try {
            furnaceInventories.open(viewer, ownerId, snapshot.furnaceId());
            return DirectOpenResult.SUCCESS;
        } catch (FurnacePersistenceException exception) {
            return DirectOpenResult.PERSISTENCE_FAILED;
        }
    }

    /** 打开玩家指定熔炉的类型、等级和永久能力升级菜单。 */
    public void openUpgrade(Player player, UUID furnaceId) {
        FurnaceSnapshot snapshot = furnaces.snapshot(player.getUniqueId(), furnaceId).orElse(null);
        if (snapshot == null) {
            player.sendMessage(messages.colored("command.furnace-not-found"));
            openMain(player);
            return;
        }
        UpgradeMenuHolder holder = new UpgradeMenuHolder(player.getUniqueId(), furnaceId);
        Inventory inventory = Bukkit.createInventory(
                holder,
                renderer.upgradeSize(),
                renderer.upgradeTitle(player, snapshot)
        );
        holder.attach(inventory);
        sessions.put(player.getUniqueId(), holder);
        renderer.renderUpgrade(player, inventory, snapshot);
        player.openInventory(inventory);
    }

    /** 处理主菜单或升级菜单点击；返回是否属于导航视图。 */
    public boolean handleClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        InventoryHolder holder = resolve(event.getView().getTopInventory(), player.getUniqueId());
        if (holder == null) {
            return false;
        }
        event.setCancelled(true);
        if (closingSessions.contains(player.getUniqueId())) {
            return true;
        }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlot() < 0 || event.getRawSlot() >= topSize) {
            return true;
        }
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
            return true;
        }
        if (holder instanceof MainMenuHolder main) {
            handleMainClick(player, main, event.getRawSlot(), event.isRightClick());
        } else if (holder instanceof UpgradeMenuHolder upgrade) {
            handleUpgradeClick(player, upgrade, event.getRawSlot(), event.isRightClick());
        }
        return true;
    }

    /** 取消任何导航菜单拖拽，避免取走只读显示物。 */
    public boolean handleDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        if (resolve(event.getView().getTopInventory(), player.getUniqueId()) == null) {
            return false;
        }
        event.setCancelled(true);
        return true;
    }

    /** 清理已关闭的当前导航会话。 */
    public void handleClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        InventoryHolder holder = resolve(event.getInventory(), player.getUniqueId());
        if (holder != null) {
            closingSessions.remove(player.getUniqueId());
            sessions.remove(player.getUniqueId(), holder);
        }
    }

    /** 在后台状态变化时刷新该玩家当前打开的主菜单。 */
    public void refresh(FurnaceSnapshot snapshot) {
        if (closingSessions.contains(snapshot.ownerId())) {
            return;
        }
        InventoryHolder holder = sessions.get(snapshot.ownerId());
        if (holder instanceof MainMenuHolder main) {
            Player player = Bukkit.getPlayer(snapshot.ownerId());
            renderMain(player, main, furnaces.list(snapshot.ownerId()));
        }
    }

    /** 关闭导航视图并切换到新加载的菜单布局。 */
    public void reloadRenderer(NavigationMenuRenderer newRenderer) {
        closeAll();
        renderer = newRenderer;
    }

    /** 关闭全部打开中的导航菜单。 */
    public void closeAll() {
        for (Map.Entry<UUID, InventoryHolder> entry : List.copyOf(sessions.entrySet())) {
            UUID playerId = entry.getKey();
            InventoryHolder holder = entry.getValue();
            closingSessions.add(playerId);
            if (scheduler == null) {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null) {
                    player.closeInventory();
                }
                cleanupSession(playerId, holder);
                continue;
            }
            scheduler.runPlayer(playerId, player -> {
                if (resolve(player.getOpenInventory().getTopInventory(), playerId) == holder) {
                    player.closeInventory();
                }
                cleanupSession(playerId, holder);
            }, () -> cleanupSession(playerId, holder));
        }
    }

    /** Folia 停用阶段只清理导航会话，不为已禁用插件注册实体任务。 */
    public void discardAllForDisable() {
        sessions.clear();
        closingSessions.clear();
    }

    /** 只在 holder 仍为当前导航会话时清理关闭标记。 */
    private void cleanupSession(UUID playerId, InventoryHolder holder) {
        if (sessions.remove(playerId, holder)) {
            closingSessions.remove(playerId);
        }
    }

    /** 执行主菜单中的左键打开、右键升级、购买或普通按钮动作。 */
    private void handleMainClick(Player player, MainMenuHolder holder, int slot, boolean rightClick) {
        if (!rightClick && renderer.isPurchaseSlot(slot)) {
            if (furnaces.list(player.getUniqueId()).size() >= permissions.maxFurnaces(player)) {
                player.sendMessage(messages.colored("command.transaction.max-furnaces"));
                return;
            }
            if (upgrades != null) {
                Result result = upgrades.purchaseFurnace(player, System.currentTimeMillis());
                sendTransactionResult(player, result);
                openMain(player);
                return;
            }
            Optional<FurnaceSnapshot> purchased;
            try {
                purchased = furnaces.purchase(player.getUniqueId(), System.currentTimeMillis());
            } catch (FurnacePersistenceException exception) {
                player.sendMessage(messages.colored("command.persistence-failed"));
                return;
            }
            if (purchased.isEmpty()) {
                player.sendMessage(messages.colored("command.purchase.max"));
            } else {
                player.sendMessage(messages.colored(
                        "command.purchase.success",
                        "index", Integer.toString(purchased.get().furnaceIndex())
                ));
            }
            openMain(player);
            return;
        }
        UUID furnaceId = holder.furnaceAt(slot);
        if (furnaceId != null) {
            if (rightClick) {
                openUpgrade(player, furnaceId);
            } else {
                sessions.remove(player.getUniqueId(), holder);
                furnaceInventories.open(player, furnaceId);
            }
            return;
        }
        List<FurnaceSnapshot> snapshots = furnaces.list(player.getUniqueId());
        actionExecutor.execute(player, renderer.mainActions(
                player,
                slot,
                rightClick,
                snapshots.size(),
                permissions.maxFurnaces(player)
        ));
    }

    /** 执行类型、升级、返回或升级菜单普通按钮动作。 */
    private void handleUpgradeClick(
            Player player,
            UpgradeMenuHolder holder,
            int slot,
            boolean rightClick
    ) {
        if (!rightClick && renderer.isReturnSlot(slot)) {
            openMain(player);
            return;
        }
        FurnaceType type = rightClick ? null : renderer.upgradeTypeAt(slot);
        FurnaceUpgradeType upgradeType = rightClick ? null : renderer.furnaceUpgradeAt(slot);
        FurnaceUnlockType unlockType = rightClick ? null : renderer.furnaceUnlockAt(slot);
        if (type == null && upgradeType == null && unlockType == null) {
            FurnaceSnapshot snapshot = furnaces.snapshot(
                    player.getUniqueId(), holder.furnaceId()
            ).orElse(null);
            if (snapshot != null) {
                actionExecutor.execute(
                        player,
                        renderer.upgradeActions(player, slot, rightClick, snapshot)
                );
            }
            return;
        }
        if (upgrades != null) {
            Result transaction;
            if (type != null) {
                transaction = upgrades.switchType(
                        player, holder.furnaceId(), type, System.currentTimeMillis()
                );
            } else if (upgradeType != null) {
                transaction = upgrades.upgrade(
                        player, holder.furnaceId(), upgradeType, System.currentTimeMillis()
                );
            } else {
                transaction = upgrades.unlock(
                        player, holder.furnaceId(), unlockType, System.currentTimeMillis()
                );
            }
            sendTransactionResult(player, transaction);
            if (transaction.status() == UpgradeTransactionService.Status.SUCCESS) {
                if (type != null) {
                    openMain(player);
                } else {
                    openUpgrade(player, holder.furnaceId());
                }
            }
            return;
        }
        if (type == null) {
            return;
        }
        if (!permissions.canSwitchType(player, type)) {
            player.sendMessage(messages.colored("command.transaction.no-permission"));
            return;
        }
        FurnaceTypeChange result;
        try {
            result = furnaces.changeType(
                    player.getUniqueId(), holder.furnaceId(), type, System.currentTimeMillis()
            );
        } catch (FurnacePersistenceException exception) {
            player.sendMessage(messages.colored("command.persistence-failed"));
            return;
        }
        String key = switch (result) {
            case SUCCESS -> "command.upgrade.success";
            case NOT_EMPTY -> "command.upgrade.not-empty";
            case SAME_TYPE -> "command.upgrade.same-type";
            case NOT_FOUND -> "command.furnace-not-found";
        };
        player.sendMessage(messages.colored(key));
        if (result == FurnaceTypeChange.SUCCESS) {
            openMain(player);
        }
    }

    /** 发送统一升级事务结果，并在成功时附带实际收费信息。 */
    private void sendTransactionResult(Player player, Result result) {
        String key = "command.transaction." + result.status().name().toLowerCase(java.util.Locale.ROOT)
                .replace('_', '-');
        String provider = result.price() == null
                ? "-"
                : messages.get("variables.provider." + result.price().provider().configKey());
        String price = result.price() == null ? "-" : result.price().displayAmount();
        String index = result.snapshot() == null
                ? "-"
                : Integer.toString(result.snapshot().furnaceIndex());
        player.sendMessage(messages.colored(
                key,
                "provider", provider,
                "price", price,
                "index", index
        ));
    }

    /** 将主菜单槽位绑定到本次快照中的熔炉 ID 并执行渲染。 */
    private void renderMain(Player player, MainMenuHolder holder, List<FurnaceSnapshot> snapshots) {
        Map<Integer, UUID> mapping = new LinkedHashMap<>();
        List<Integer> slots = renderer.furnaceSlots();
        for (int index = 0; index < snapshots.size() && index < slots.size(); index++) {
            mapping.put(slots.get(index), snapshots.get(index).furnaceId());
        }
        holder.mapFurnaces(mapping);
        renderer.renderMain(
                player,
                holder.getInventory(),
                snapshots,
                permissions.maxFurnaces(player)
        );
    }

    /** 通过原始 holder 或当前库存实例识别导航会话。 */
    private InventoryHolder resolve(Inventory inventory, UUID playerId) {
        InventoryHolder nativeHolder = inventory.getHolder();
        if (ownedBy(nativeHolder, playerId)) {
            return nativeHolder;
        }
        InventoryHolder session = sessions.get(playerId);
        return ownedBy(session, playerId) && session.getInventory() == inventory ? session : null;
    }

    /** 判断导航 holder 是否属于指定玩家。 */
    private boolean ownedBy(InventoryHolder holder, UUID playerId) {
        return holder instanceof MainMenuHolder main && main.ownerId().equals(playerId)
                || holder instanceof UpgradeMenuHolder upgrade && upgrade.ownerId().equals(playerId);
    }

    /** 表示按序号直接打开熔炉的结果。 */
    public enum DirectOpenResult {
        SUCCESS,
        NOT_FOUND,
        PERSISTENCE_FAILED
    }
}
