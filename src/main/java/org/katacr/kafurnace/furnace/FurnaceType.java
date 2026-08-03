package org.katacr.kafurnace.furnace;

import org.bukkit.Material;

/** 定义虚拟熔炉可使用的三种原版烹饪设备类型。 */
public enum FurnaceType {
    FURNACE(Material.FURNACE),
    BLAST_FURNACE(Material.BLAST_FURNACE),
    SMOKER(Material.SMOKER);

    private final Material icon;

    /** 绑定类型对应的原版物品图标。 */
    FurnaceType(Material icon) {
        this.icon = icon;
    }

    /** 返回适合在菜单中显示该类型的原版材质。 */
    public Material icon() {
        return icon;
    }
}
