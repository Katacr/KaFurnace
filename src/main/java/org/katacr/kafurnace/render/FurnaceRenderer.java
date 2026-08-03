package org.katacr.kafurnace.render;

import org.bukkit.inventory.InventoryView;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;

/** 将只读熔炉快照转换为玩家当前原版熔炉界面的视觉进度。 */
@FunctionalInterface
public interface FurnaceRenderer {
    /** 更新指定视图的火焰和加工箭头。 */
    void render(InventoryView view, FurnaceSnapshot snapshot);
}
