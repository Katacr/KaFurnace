package org.katacr.kafurnace.furnace;

import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/** 将输入物品解析为可由虚拟熔炉执行的配方。 */
@FunctionalInterface
public interface FurnaceRecipeResolver {
    /** 查找输入物品对应的熔炉配方。 */
    Optional<FurnaceRecipeSpec> resolve(ItemStack input);
}
