package org.katacr.kafurnace.inventory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FurnaceExtraction;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceRecipeResolver;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.render.FurnaceRenderer;
import org.katacr.kafurnace.service.FurnaceService;

/** 创建原版熔炉界面并显式执行所有受支持的虚拟槽位事务。 */
public final class FurnaceInventoryController {
    private static final int INPUT_SLOT = 0;
    private static final int FUEL_SLOT = 1;
    private static final int OUTPUT_SLOT = 2;

    private final FurnaceService furnaces;
    private final FurnaceRecipeResolver recipes;
    private final FurnaceFuelRegistry fuels;
    private final FurnaceRenderer renderer;
    private final MessageService messages;
    private final Map<UUID, VirtualFurnaceHolder> sessions = new HashMap<>();

    /** 创建连接领域服务、物品校验器和进度渲染器的库存控制器。 */
    public FurnaceInventoryController(
            FurnaceService furnaces,
            FurnaceRecipeResolver recipes,
            FurnaceFuelRegistry fuels,
            FurnaceRenderer renderer,
            MessageService messages
    ) {
        this.furnaces = furnaces;
        this.recipes = recipes;
        this.fuels = fuels;
        this.renderer = renderer;
        this.messages = messages;
    }

    /** 为玩家打开或重新创建其个人原版熔炉视图。 */
    public void open(Player player) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(player.getUniqueId(), now);
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(snapshot.ownerId(), snapshot.furnaceId());
        Inventory inventory = Bukkit.createInventory(holder, InventoryType.FURNACE, messages.colored("inventory.title"));
        holder.attach(inventory);
        sessions.put(player.getUniqueId(), holder);
        writeSlots(inventory, snapshot);
        InventoryView view = player.openInventory(inventory);
        renderer.render(view, snapshot);
    }

    /** 处理一次库存点击；返回 true 表示属于 KaFurnace 视图。 */
    public boolean handleClick(InventoryClickEvent event) {
        Optional<VirtualFurnaceHolder> optionalHolder = holder(event.getView().getTopInventory());
        if (optionalHolder.isEmpty() || !(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        VirtualFurnaceHolder holder = optionalHolder.get();
        if (!holder.ownerId().equals(player.getUniqueId())) {
            event.setCancelled(true);
            return true;
        }

        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlot() < 0) {
            return true;
        }
        if (event.getRawSlot() >= topSize) {
            if (event.isShiftClick()) {
                event.setCancelled(true);
                shiftFromPlayer(event, player, holder);
            } else if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
                event.setCancelled(true);
            }
            return true;
        }

        event.setCancelled(true);
        if (event.isShiftClick()) {
            shiftFromVirtual(player, holder, event.getRawSlot());
            return true;
        }
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
            return true;
        }
        if (event.getRawSlot() == OUTPUT_SLOT) {
            takeOutputToCursor(player, holder, event.isRightClick());
        } else if (event.getRawSlot() == INPUT_SLOT || event.getRawSlot() == FUEL_SLOT) {
            interactStorageSlot(player, holder, event.getRawSlot(), event.isRightClick());
        }
        return true;
    }

    /** 取消任何触及虚拟顶部库存的拖拽事务。 */
    public boolean handleDrag(InventoryDragEvent event) {
        Optional<VirtualFurnaceHolder> holder = holder(event.getView().getTopInventory());
        if (holder.isEmpty()) {
            return false;
        }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) {
            event.setCancelled(true);
        }
        return true;
    }

    /** 在界面关闭后移除会话引用，物品本身始终保存在领域状态。 */
    public void handleClose(Player player, Inventory inventory) {
        holder(inventory).ifPresent(holder -> sessions.remove(player.getUniqueId(), holder));
    }

    /** 用最新快照刷新打开中的槽位与进度。 */
    public void refresh(FurnaceSnapshot snapshot) {
        VirtualFurnaceHolder holder = sessions.get(snapshot.ownerId());
        if (holder == null || !holder.furnaceId().equals(snapshot.furnaceId())) {
            return;
        }
        writeSlots(holder.getInventory(), snapshot);
        Player player = Bukkit.getPlayer(snapshot.ownerId());
        if (player != null && player.getOpenInventory().getTopInventory() == holder.getInventory()) {
            renderer.render(player.getOpenInventory(), snapshot);
        }
    }

    /** 关闭插件持有的全部打开视图。 */
    public void closeAll() {
        for (UUID playerId : List.copyOf(sessions.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) {
                player.closeInventory();
            }
        }
        sessions.clear();
    }

    /** 重放原料或燃料顶部槽位与玩家光标之间的普通点击。 */
    private void interactStorageSlot(Player player, VirtualFurnaceHolder holder, int slot, boolean rightClick) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(holder.ownerId(), now);
        ItemStack current = slot == INPUT_SLOT ? snapshot.input() : snapshot.fuel();
        InventoryTransfer.Result result = InventoryTransfer.interact(
                current,
                player.getItemOnCursor(),
                rightClick,
                item -> slot == INPUT_SLOT ? recipes.resolve(item).isPresent() : fuels.resolve(item).isPresent()
        );
        if (!result.changed()) {
            return;
        }
        player.setItemOnCursor(result.cursor());
        FurnaceSnapshot updated = slot == INPUT_SLOT
                ? furnaces.replaceInput(holder.ownerId(), result.slot(), now)
                : furnaces.replaceFuel(holder.ownerId(), result.slot(), now);
        refresh(updated);
    }

    /** 把玩家背包中的受支持物品 Shift 合并到对应虚拟槽位。 */
    private void shiftFromPlayer(InventoryClickEvent event, Player player, VirtualFurnaceHolder holder) {
        long now = System.currentTimeMillis();
        ItemStack moving = copy(event.getCurrentItem());
        if (empty(moving)) {
            return;
        }
        int targetSlot;
        if (fuels.resolve(moving).isPresent()) {
            targetSlot = FUEL_SLOT;
        } else if (recipes.resolve(moving).isPresent()) {
            targetSlot = INPUT_SLOT;
        } else {
            return;
        }

        FurnaceSnapshot snapshot = furnaces.settleOnline(holder.ownerId(), now);
        ItemStack target = targetSlot == INPUT_SLOT ? snapshot.input() : snapshot.fuel();
        if (!empty(target) && !target.isSimilar(moving)) {
            return;
        }
        InventoryTransfer.Result result = InventoryTransfer.interact(target, moving, false, ignored -> true);
        if (!result.changed()) {
            return;
        }
        event.setCurrentItem(result.cursor());
        FurnaceSnapshot updated = targetSlot == INPUT_SLOT
                ? furnaces.replaceInput(holder.ownerId(), result.slot(), now)
                : furnaces.replaceFuel(holder.ownerId(), result.slot(), now);
        refresh(updated);
    }

    /** 把虚拟顶部槽位物品按背包容量 Shift 转移给玩家。 */
    private void shiftFromVirtual(Player player, VirtualFurnaceHolder holder, int slot) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(holder.ownerId(), now);
        if (slot == OUTPUT_SLOT) {
            int capacity = capacity(player.getInventory(), snapshot.output());
            takeOutputToInventory(player, holder, capacity);
            return;
        }
        ItemStack moving = slot == INPUT_SLOT ? snapshot.input() : slot == FUEL_SLOT ? snapshot.fuel() : null;
        if (empty(moving)) {
            return;
        }
        int capacity = capacity(player.getInventory(), moving);
        int moved = Math.min(capacity, moving.getAmount());
        if (moved <= 0) {
            return;
        }
        ItemStack transferred = moving.clone();
        transferred.setAmount(moved);
        player.getInventory().addItem(transferred);
        moving.setAmount(moving.getAmount() - moved);
        FurnaceSnapshot updated = slot == INPUT_SLOT
                ? furnaces.replaceInput(holder.ownerId(), copy(moving), now)
                : furnaces.replaceFuel(holder.ownerId(), copy(moving), now);
        refresh(updated);
    }

    /** 将可提取产物放入相容光标，并同步结算对应经验。 */
    private void takeOutputToCursor(Player player, VirtualFurnaceHolder holder, boolean rightClick) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(holder.ownerId(), now);
        ItemStack output = snapshot.output();
        ItemStack cursor = copy(player.getItemOnCursor());
        if (empty(output) || (!empty(cursor) && !cursor.isSimilar(output))) {
            return;
        }
        int cursorAmount = empty(cursor) ? 0 : cursor.getAmount();
        int capacity = output.getMaxStackSize() - cursorAmount;
        int requested = rightClick ? (output.getAmount() + 1) / 2 : output.getAmount();
        int amount = Math.min(capacity, requested);
        Optional<FurnaceExtraction> extraction = furnaces.extractOutput(holder.ownerId(), amount, now);
        if (extraction.isEmpty()) {
            return;
        }
        ItemStack taken = extraction.get().item();
        if (empty(cursor)) {
            cursor = taken;
        } else {
            cursor.setAmount(cursor.getAmount() + taken.getAmount());
        }
        player.setItemOnCursor(cursor);
        grantExperience(player, extraction.get().experience());
        furnaces.snapshot(holder.ownerId()).ifPresent(this::refresh);
    }

    /** 按已计算容量将产物转入玩家背包并结算经验。 */
    private void takeOutputToInventory(Player player, VirtualFurnaceHolder holder, int capacity) {
        long now = System.currentTimeMillis();
        FurnaceSnapshot snapshot = furnaces.settleOnline(holder.ownerId(), now);
        ItemStack output = snapshot.output();
        if (empty(output) || capacity <= 0) {
            return;
        }
        int amount = Math.min(capacity, output.getAmount());
        furnaces.extractOutput(holder.ownerId(), amount, now).ifPresent(extraction -> {
            player.getInventory().addItem(extraction.item());
            grantExperience(player, extraction.experience());
            furnaces.snapshot(holder.ownerId()).ifPresent(this::refresh);
        });
    }

    /** 使用原版概率舍入方式把小数经验转换成玩家经验点。 */
    private void grantExperience(Player player, double experience) {
        int points = (int) Math.floor(experience);
        double fraction = experience - points;
        if (fraction > 0.0D && ThreadLocalRandom.current().nextDouble() < fraction) {
            points++;
        }
        if (points > 0) {
            player.giveExp(points);
        }
    }

    /** 计算玩家存储槽位可接收指定同类物品的总数量。 */
    private int capacity(Inventory inventory, ItemStack item) {
        if (empty(item)) {
            return 0;
        }
        int capacity = 0;
        for (ItemStack existing : inventory.getStorageContents()) {
            if (empty(existing)) {
                capacity += item.getMaxStackSize();
            } else if (existing.isSimilar(item)) {
                capacity += Math.max(0, existing.getMaxStackSize() - existing.getAmount());
            }
        }
        return capacity;
    }

    /** 用权威快照覆盖仅作显示用途的原版熔炉三个槽位。 */
    private void writeSlots(Inventory inventory, FurnaceSnapshot snapshot) {
        inventory.setItem(INPUT_SLOT, snapshot.input());
        inventory.setItem(FUEL_SLOT, snapshot.fuel());
        inventory.setItem(OUTPUT_SLOT, snapshot.output());
    }

    /** 识别一个顶部库存是否属于 KaFurnace 虚拟视图。 */
    private Optional<VirtualFurnaceHolder> holder(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder();
        return holder instanceof VirtualFurnaceHolder virtual ? Optional.of(virtual) : Optional.empty();
    }

    /** 判断 Bukkit 物品是否为空引用、空气或零数量。 */
    private boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** 返回用于事务计算的物品副本，空物品统一使用 null。 */
    private ItemStack copy(ItemStack item) {
        return empty(item) ? null : item.clone();
    }
}
