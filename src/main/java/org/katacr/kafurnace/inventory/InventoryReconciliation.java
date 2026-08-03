package org.katacr.kafurnace.inventory;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** 计算箱子界面显示槽与虚拟权威槽之间的物品守恒补偿。 */
final class InventoryReconciliation {
    private InventoryReconciliation() {
    }

    /**
     * 比较权威槽位和箱子显示槽位，返回应从玩家收回及应返还玩家的物品。
     * 槽物品在三个顶部槽之间换位时按总量抵消，不会被重复补偿。
     */
    static Compensation compare(ItemStack[] expected, ItemStack[] actual) {
        List<Group> expectedGroups = group(expected);
        List<Group> actualGroups = group(actual);
        List<ItemStack> removeFromPlayer = new ArrayList<>();
        List<ItemStack> returnToPlayer = new ArrayList<>();

        for (Group expectedGroup : expectedGroups) {
            int matched = take(actualGroups, expectedGroup.item, expectedGroup.amount);
            appendStacks(removeFromPlayer, expectedGroup.item, expectedGroup.amount - matched);
        }
        for (Group actualGroup : actualGroups) {
            appendStacks(returnToPlayer, actualGroup.item, actualGroup.amount);
        }
        return new Compensation(removeFromPlayer, returnToPlayer);
    }

    /** 把槽位数组按 ItemStack 相似性合并为不受槽位位置影响的物品组。 */
    private static List<Group> group(ItemStack[] items) {
        List<Group> groups = new ArrayList<>();
        if (items == null) {
            return groups;
        }
        for (ItemStack item : items) {
            if (empty(item)) {
                continue;
            }
            Group existing = groups.stream().filter(group -> group.item.isSimilar(item)).findFirst().orElse(null);
            if (existing == null) {
                groups.add(new Group(item.clone(), item.getAmount()));
            } else {
                existing.amount += item.getAmount();
            }
        }
        return groups;
    }

    /** 从相似的实际物品组中扣除最多指定数量并返回匹配量。 */
    private static int take(List<Group> groups, ItemStack expected, int amount) {
        int remaining = amount;
        for (Group group : groups) {
            if (remaining <= 0 || group.amount <= 0 || !group.item.isSimilar(expected)) {
                continue;
            }
            int matched = Math.min(remaining, group.amount);
            group.amount -= matched;
            remaining -= matched;
        }
        return amount - remaining;
    }

    /** 把任意数量拆成不超过物品最大堆叠数的独立副本。 */
    private static void appendStacks(List<ItemStack> target, ItemStack sample, int amount) {
        int remaining = amount;
        while (remaining > 0) {
            ItemStack stack = sample.clone();
            int stackAmount = Math.min(remaining, Math.max(1, stack.getMaxStackSize()));
            stack.setAmount(stackAmount);
            target.add(stack);
            remaining -= stackAmount;
        }
    }

    /** 判断一个 Bukkit 物品是否不代表真实物品。 */
    private static boolean empty(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** 保存一次守恒修复中两个方向的物品补偿副本。 */
    record Compensation(List<ItemStack> removeFromPlayer, List<ItemStack> returnToPlayer) {
        /** 复制补偿列表，避免调用方修改计算结果。 */
        Compensation {
            removeFromPlayer = copy(removeFromPlayer);
            returnToPlayer = copy(returnToPlayer);
        }

        /** 判断三个虚拟物品槽是否保持守恒且无需修复。 */
        boolean isEmpty() {
            return removeFromPlayer.isEmpty() && returnToPlayer.isEmpty();
        }

        /** 返回隔离后的物品列表副本。 */
        private static List<ItemStack> copy(List<ItemStack> source) {
            return source.stream().map(ItemStack::clone).toList();
        }
    }

    /** 保存一种相似物品及尚未匹配的总数量。 */
    private static final class Group {
        private final ItemStack item;
        private int amount;

        /** 创建具有指定样本和总量的可变匹配组。 */
        private Group(ItemStack item, int amount) {
            this.item = item;
            this.amount = amount;
        }
    }
}
