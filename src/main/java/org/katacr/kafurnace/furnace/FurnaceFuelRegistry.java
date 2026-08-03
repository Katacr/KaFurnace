package org.katacr.kafurnace.furnace;

import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/** 查询物品是否为虚拟熔炉可消耗的燃料。 */
@FunctionalInterface
public interface FurnaceFuelRegistry {
    /** 返回消耗一个给定燃料物品时应应用的燃烧规则。 */
    Optional<FuelSpec> resolve(ItemStack fuel);
}
