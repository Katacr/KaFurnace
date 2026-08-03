package org.katacr.kafurnace.furnace;

import org.bukkit.inventory.ItemStack;

/** 返回一次产物取出事务中的物品和对应经验。 */
public record FurnaceExtraction(ItemStack item, double experience) {
    /** 校验取出物品与经验并保存隔离副本。 */
    public FurnaceExtraction {
        item = FurnaceItems.copy(item);
        if (FurnaceItems.isEmpty(item)) {
            throw new IllegalArgumentException("extracted item must not be empty");
        }
        if (experience < 0.0D) {
            throw new IllegalArgumentException("experience must not be negative");
        }
    }

    /** 返回取出物品副本。 */
    @Override
    public ItemStack item() {
        return FurnaceItems.copy(item);
    }
}
