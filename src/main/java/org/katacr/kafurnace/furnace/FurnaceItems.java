package org.katacr.kafurnace.furnace;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** 提供虚拟槽位统一使用的 ItemStack 空值与复制操作。 */
final class FurnaceItems {
    /** 禁止实例化纯静态物品辅助类。 */
    private FurnaceItems() {
    }

    /** 判断物品是否为空气或空引用。 */
    static boolean isEmpty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** 返回规范化副本，空物品统一返回 null。 */
    static ItemStack copy(ItemStack item) {
        return isEmpty(item) ? null : item.clone();
    }

    /** 比较忽略堆叠数量后的完整物品签名。 */
    static boolean sameSignature(ItemStack first, ItemStack second) {
        if (isEmpty(first) || isEmpty(second)) {
            return isEmpty(first) && isEmpty(second);
        }
        return first.isSimilar(second);
    }

    /** 从物品堆中移除指定数量并在耗尽时返回 null。 */
    static ItemStack subtract(ItemStack item, int amount) {
        if (isEmpty(item) || amount <= 0 || item.getAmount() < amount) {
            throw new IllegalArgumentException("invalid item subtraction");
        }
        ItemStack updated = item.clone();
        updated.setAmount(updated.getAmount() - amount);
        return copy(updated);
    }
}
