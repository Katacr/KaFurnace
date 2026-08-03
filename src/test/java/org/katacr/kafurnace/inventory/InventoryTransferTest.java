package org.katacr.kafurnace.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证取消原版事件后显式重放的槽位与光标事务。 */
class InventoryTransferTest {
    /** 初始化基础 ItemStack 相似性判断所需的最小 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证左键会把光标整堆放入空槽。 */
    @Test
    void leftClickPlacesWholeStack() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                null,
                new ItemStack(Material.IRON_ORE, 8),
                false,
                ignored -> true
        );

        assertTrue(result.changed());
        assertEquals(8, result.slot().getAmount());
        assertNull(result.cursor());
    }

    /** 验证右键只向空槽放入一个物品。 */
    @Test
    void rightClickPlacesOneItem() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                null,
                new ItemStack(Material.COAL, 8),
                true,
                ignored -> true
        );

        assertEquals(1, result.slot().getAmount());
        assertEquals(7, result.cursor().getAmount());
    }

    /** 验证空光标右键会拿走向上取整的一半槽位物品。 */
    @Test
    void rightClickTakesHalfStack() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                new ItemStack(Material.COAL, 5),
                null,
                true,
                ignored -> true
        );

        assertEquals(2, result.slot().getAmount());
        assertEquals(3, result.cursor().getAmount());
    }

    /** 验证同类物品合并不会超过最大堆叠数。 */
    @Test
    void mergeRespectsStackLimit() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                new ItemStack(Material.COAL, 63),
                new ItemStack(Material.COAL, 4),
                false,
                ignored -> true
        );

        assertEquals(64, result.slot().getAmount());
        assertEquals(3, result.cursor().getAmount());
    }

    /** 验证不被目标槽接受的光标物品不会发生任何变化。 */
    @Test
    void rejectedItemDoesNotChangeTransaction() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                new ItemStack(Material.COAL, 3),
                new ItemStack(Material.DIAMOND, 2),
                false,
                item -> item.getType() == Material.COAL
        );

        assertFalse(result.changed());
        assertEquals(3, result.slot().getAmount());
        assertEquals(2, result.cursor().getAmount());
    }

    /** 验证左键可在两个受支持但签名不同的物品堆之间交换。 */
    @Test
    void leftClickSwapsDifferentAcceptedStacks() {
        InventoryTransfer.Result result = InventoryTransfer.interact(
                new ItemStack(Material.COAL, 3),
                new ItemStack(Material.CHARCOAL, 2),
                false,
                ignored -> true
        );

        assertTrue(result.changed());
        assertEquals(Material.CHARCOAL, result.slot().getType());
        assertEquals(Material.COAL, result.cursor().getType());
    }
}
