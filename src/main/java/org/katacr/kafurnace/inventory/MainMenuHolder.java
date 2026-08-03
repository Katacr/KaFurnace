package org.katacr.kafurnace.inventory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** 标记玩家熔炉列表主菜单并保存本次渲染的槽位到熔炉 ID 映射。 */
public final class MainMenuHolder implements InventoryHolder {
    private final UUID ownerId;
    private final Map<Integer, UUID> furnaceIdsBySlot = new LinkedHashMap<>();
    private Inventory inventory;
    private boolean selectingUpgrade;

    /** 创建尚未绑定 Bukkit Inventory 的玩家主菜单标记。 */
    public MainMenuHolder(UUID ownerId) {
        this.ownerId = ownerId;
    }

    /** 绑定主菜单库存。 */
    public void attach(Inventory inventory) {
        if (this.inventory != null) {
            throw new IllegalStateException("inventory already attached");
        }
        this.inventory = inventory;
    }

    /** 返回主菜单所有者。 */
    public UUID ownerId() {
        return ownerId;
    }

    /** 替换一次渲染对应的熔炉槽位映射。 */
    public void mapFurnaces(Map<Integer, UUID> mapping) {
        furnaceIdsBySlot.clear();
        furnaceIdsBySlot.putAll(mapping);
    }

    /** 返回指定槽位当前显示的熔炉 ID。 */
    public UUID furnaceAt(int slot) {
        return furnaceIdsBySlot.get(slot);
    }

    /** 返回是否正在等待玩家选择要升级的熔炉。 */
    public boolean selectingUpgrade() {
        return selectingUpgrade;
    }

    /** 切换等待升级目标的交互状态。 */
    public void selectingUpgrade(boolean selectingUpgrade) {
        this.selectingUpgrade = selectingUpgrade;
    }

    /** 返回与持有者绑定的库存。 */
    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
