package org.katacr.kafurnace.inventory;

import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** 标记一座指定虚拟熔炉的设备类型选择菜单。 */
public final class UpgradeMenuHolder implements InventoryHolder {
    private final UUID ownerId;
    private final UUID furnaceId;
    private Inventory inventory;

    /** 创建尚未绑定 Bukkit Inventory 的升级菜单标记。 */
    public UpgradeMenuHolder(UUID ownerId, UUID furnaceId) {
        this.ownerId = ownerId;
        this.furnaceId = furnaceId;
    }

    /** 绑定升级菜单库存。 */
    public void attach(Inventory inventory) {
        if (this.inventory != null) {
            throw new IllegalStateException("inventory already attached");
        }
        this.inventory = inventory;
    }

    /** 返回菜单所有者。 */
    public UUID ownerId() {
        return ownerId;
    }

    /** 返回升级目标熔炉 ID。 */
    public UUID furnaceId() {
        return furnaceId;
    }

    /** 返回与持有者绑定的库存。 */
    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
