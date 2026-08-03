package org.katacr.kafurnace.inventory;

import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** 标记一个原版 Furnace Inventory 对应的玩家和虚拟熔炉。 */
public final class VirtualFurnaceHolder implements InventoryHolder {
    private final UUID ownerId;
    private final UUID furnaceId;
    private Inventory inventory;

    /** 创建尚未绑定 Bukkit Inventory 的持有者标记。 */
    public VirtualFurnaceHolder(UUID ownerId, UUID furnaceId) {
        this.ownerId = ownerId;
        this.furnaceId = furnaceId;
    }

    /** 绑定创建完成的原版熔炉库存。 */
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

    /** 返回与该持有者绑定的 Bukkit 库存。 */
    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
