package org.katacr.kafurnace.inventory;

import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;

/** 标记箱子熔炉对应的玩家、虚拟熔炉和最后一次实际渲染状态。 */
public final class VirtualFurnaceHolder implements InventoryHolder {
    private final UUID viewerId;
    private final UUID ownerId;
    private final UUID furnaceId;
    private Inventory inventory;
    private ItemStack[] renderedStorage;
    private long renderedRevision = -1L;

    /** 创建尚未绑定 Bukkit Inventory 的持有者标记。 */
    public VirtualFurnaceHolder(UUID ownerId, UUID furnaceId) {
        this(ownerId, ownerId, furnaceId);
    }

    /** 创建区分界面查看者与熔炉所有者的持有者标记。 */
    public VirtualFurnaceHolder(UUID viewerId, UUID ownerId, UUID furnaceId) {
        this.viewerId = viewerId;
        this.ownerId = ownerId;
        this.furnaceId = furnaceId;
    }

    /** 返回被授权操作该界面的查看者。 */
    public UUID viewerId() {
        return viewerId;
    }

    /** 绑定创建完成的箱子熔炉库存。 */
    public void attach(Inventory inventory) {
        if (this.inventory != null) {
            throw new IllegalStateException("inventory already attached");
        }
        this.inventory = inventory;
    }

    /** 返回熔炉所有者。 */
    public UUID ownerId() {
        return ownerId;
    }

    /** 返回虚拟熔炉 ID。 */
    public UUID furnaceId() {
        return furnaceId;
    }

    /** 记录已经写入玩家视图的全部已解锁虚拟槽和对应领域修订号。 */
    synchronized void recordRendered(FurnaceSnapshot snapshot) {
        recordRendered(
                snapshot,
                snapshot.upgrades().inputSlotLevel(),
                snapshot.upgrades().fuelSlotLevel(),
                snapshot.upgrades().outputSlotLevel()
        );
    }

    /** 记录当前布局实际可见的已解锁槽位，允许自定义布局少于六个位置。 */
    synchronized void recordRendered(
            FurnaceSnapshot snapshot,
            int visibleInputs,
            int visibleFuels,
            int visibleOutputs
    ) {
        java.util.List<ItemStack> rendered = new java.util.ArrayList<>();
        rendered.addAll(snapshot.inputs().subList(0, visibleInputs));
        rendered.addAll(snapshot.fuels().subList(0, visibleFuels));
        rendered.addAll(snapshot.outputs().subList(0, visibleOutputs));
        renderedStorage = rendered.toArray(ItemStack[]::new);
        renderedRevision = snapshot.revision();
    }

    /** 返回最后一次实际渲染的三个虚拟槽副本，尚未渲染时返回 null。 */
    synchronized ItemStack[] renderedStorage() {
        if (renderedStorage == null) {
            return null;
        }
        ItemStack[] copy = new ItemStack[renderedStorage.length];
        for (int index = 0; index < renderedStorage.length; index++) {
            copy[index] = renderedStorage[index] == null ? null : renderedStorage[index].clone();
        }
        return copy;
    }

    /** 判断一个排队的后台快照是否早于当前已经渲染的状态。 */
    synchronized boolean isOlderThanRendered(FurnaceSnapshot snapshot) {
        return snapshot.revision() < renderedRevision;
    }

    /** 返回与该持有者绑定的 Bukkit 库存。 */
    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
