package org.katacr.kafurnace.inventory;

import java.util.function.Predicate;
import org.bukkit.inventory.ItemStack;

/** 计算取消原版事务后，输入/燃料槽与光标之间的一次安全搬运。 */
final class InventoryTransfer {
    /** 禁止实例化纯静态库存事务计算器。 */
    private InventoryTransfer() {
    }

    /** 按原版常见左右键规则计算新槽位和新光标。 */
    static Result interact(ItemStack slot, ItemStack cursor, boolean rightClick, Predicate<ItemStack> accepted) {
        ItemStack normalizedSlot = copy(slot);
        ItemStack normalizedCursor = copy(cursor);

        if (empty(normalizedCursor)) {
            if (empty(normalizedSlot)) {
                return new Result(null, null, false);
            }
            int amount = rightClick ? (normalizedSlot.getAmount() + 1) / 2 : normalizedSlot.getAmount();
            ItemStack taken = normalizedSlot.clone();
            taken.setAmount(amount);
            normalizedSlot.setAmount(normalizedSlot.getAmount() - amount);
            return new Result(copy(normalizedSlot), taken, true);
        }

        if (!accepted.test(normalizedCursor)) {
            return new Result(normalizedSlot, normalizedCursor, false);
        }

        if (empty(normalizedSlot)) {
            int amount = rightClick ? 1 : normalizedCursor.getAmount();
            ItemStack placed = normalizedCursor.clone();
            placed.setAmount(amount);
            normalizedCursor.setAmount(normalizedCursor.getAmount() - amount);
            return new Result(placed, copy(normalizedCursor), true);
        }

        if (normalizedSlot.isSimilar(normalizedCursor)) {
            int space = normalizedSlot.getMaxStackSize() - normalizedSlot.getAmount();
            int moved = rightClick ? Math.min(1, space) : Math.min(space, normalizedCursor.getAmount());
            if (moved <= 0) {
                return new Result(normalizedSlot, normalizedCursor, false);
            }
            normalizedSlot.setAmount(normalizedSlot.getAmount() + moved);
            normalizedCursor.setAmount(normalizedCursor.getAmount() - moved);
            return new Result(normalizedSlot, copy(normalizedCursor), true);
        }

        if (!rightClick) {
            return new Result(normalizedCursor, normalizedSlot, true);
        }
        return new Result(normalizedSlot, normalizedCursor, false);
    }

    /** 判断槽位或光标物品是否应视为空。 */
    private static boolean empty(ItemStack item) {
        return item == null || item.getAmount() <= 0 || item.getType().isAir();
    }

    /** 返回规范化物品副本，空物品统一使用 null。 */
    private static ItemStack copy(ItemStack item) {
        return empty(item) ? null : item.clone();
    }

    /** 保存一次计算后的槽位、光标和变化标记。 */
    record Result(ItemStack slot, ItemStack cursor, boolean changed) {
        /** 保存槽位和光标隔离副本，防止调用方修改计算结果。 */
        Result {
            slot = copy(slot);
            cursor = copy(cursor);
        }

        /** 返回槽位物品副本。 */
        @Override
        public ItemStack slot() {
            return copy(slot);
        }

        /** 返回光标物品副本。 */
        @Override
        public ItemStack cursor() {
            return copy(cursor);
        }
    }
}
