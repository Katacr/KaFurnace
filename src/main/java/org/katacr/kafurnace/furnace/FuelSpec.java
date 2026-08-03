package org.katacr.kafurnace.furnace;

import org.bukkit.inventory.ItemStack;

/** 描述消耗一个燃料物品后提供的燃烧时间及容器返还物。 */
public record FuelSpec(long burnDurationMillis, ItemStack remainder) {
    /** 校验燃烧时长并保存容器返还物副本。 */
    public FuelSpec {
        if (burnDurationMillis <= 0L) {
            throw new IllegalArgumentException("burnDurationMillis must be positive");
        }
        remainder = FurnaceItems.copy(remainder);
    }

    /** 返回容器返还物副本，普通燃料返回空。 */
    @Override
    public ItemStack remainder() {
        return FurnaceItems.copy(remainder);
    }
}
