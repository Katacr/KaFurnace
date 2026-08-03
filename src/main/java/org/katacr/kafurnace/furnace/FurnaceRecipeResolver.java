package org.katacr.kafurnace.furnace;

import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/** 将输入物品解析为可由虚拟熔炉执行的配方。 */
@FunctionalInterface
public interface FurnaceRecipeResolver {
    /** 只在指定设备类型的配方范围内查找输入。 */
    Optional<FurnaceRecipeSpec> resolve(FurnaceType type, ItemStack input);
}
