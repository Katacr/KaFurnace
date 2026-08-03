package org.katacr.kafurnace.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证其他插件绕过库存事务改写显示槽时的物品守恒差额。 */
class InventoryReconciliationTest {
    /** 初始化 ItemStack 相似性和最大堆叠数所需的 Bukkit 测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证未授权移出旧物品并放入新物品时生成精确的逆向补偿。 */
    @Test
    void unauthorizedRewriteProducesInversePlayerCompensation() {
        ItemStack[] expected = {
                new ItemStack(Material.IRON_ORE, 10),
                new ItemStack(Material.COAL, 5),
                new ItemStack(Material.IRON_INGOT, 2)
        };
        ItemStack[] actual = {
                new ItemStack(Material.GOLD_ORE, 3),
                new ItemStack(Material.COAL, 1),
                null
        };

        InventoryReconciliation.Compensation compensation = InventoryReconciliation.compare(expected, actual);

        assertEquals(10, amount(compensation.removeFromPlayer(), Material.IRON_ORE));
        assertEquals(4, amount(compensation.removeFromPlayer(), Material.COAL));
        assertEquals(2, amount(compensation.removeFromPlayer(), Material.IRON_INGOT));
        assertEquals(3, amount(compensation.returnToPlayer(), Material.GOLD_ORE));
    }

    /** 验证顶部槽之间的同类物品换位不会产生虚假的背包补偿。 */
    @Test
    void movementBetweenTopSlotsCancelsByTotalAmount() {
        ItemStack[] expected = {new ItemStack(Material.COAL, 4), null, null};
        ItemStack[] actual = {null, new ItemStack(Material.COAL, 4), null};

        assertTrue(InventoryReconciliation.compare(expected, actual).isEmpty());
    }

    /** 验证 Folia 全局推进后的旧显示物不会被误判为应返还玩家的真实物品。 */
    @Test
    void foregroundAdvanceComparesAgainstLastRenderedState() {
        UUID ownerId = UUID.randomUUID();
        UUID furnaceId = UUID.randomUUID();
        FurnaceSnapshot displayed = snapshot(
                furnaceId,
                ownerId,
                new ItemStack(Material.IRON_ORE, 3),
                new ItemStack(Material.COAL),
                null,
                4L
        );
        FurnaceSnapshot advanced = snapshot(
                furnaceId,
                ownerId,
                new ItemStack(Material.IRON_ORE, 2),
                null,
                new ItemStack(Material.IRON_INGOT),
                5L
        );
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(ownerId, furnaceId);
        holder.recordRendered(displayed);
        ItemStack[] stillDisplayed = {
                new ItemStack(Material.IRON_ORE, 3),
                new ItemStack(Material.COAL),
                null
        };

        InventoryReconciliation.Compensation correct = InventoryReconciliation.compare(
                holder.renderedStorage(), stillDisplayed
        );
        InventoryReconciliation.Compensation raced = InventoryReconciliation.compare(
                new ItemStack[]{advanced.input(), advanced.fuel(), advanced.output()},
                stillDisplayed
        );

        assertTrue(correct.isEmpty());
        assertEquals(1, amount(raced.returnToPlayer(), Material.IRON_ORE));
        assertEquals(1, amount(raced.returnToPlayer(), Material.COAL));
        assertTrue(holder.isOlderThanRendered(snapshot(
                furnaceId, ownerId, null, null, null, 3L
        )));
    }

    /** 创建守恒竞态测试所需的最小熔炉快照。 */
    private FurnaceSnapshot snapshot(
            UUID furnaceId,
            UUID ownerId,
            ItemStack input,
            ItemStack fuel,
            ItemStack output,
            long revision
    ) {
        return new FurnaceSnapshot(
                furnaceId,
                ownerId,
                FurnaceState.RUNNING,
                input,
                fuel,
                output,
                revision,
                0.0D,
                0.0D,
                0L,
                2_000L,
                0L,
                0L,
                0L,
                FurnaceType.FURNACE,
                1,
                FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }

    /** 汇总补偿列表中指定材质的物品数量。 */
    private int amount(Iterable<ItemStack> items, Material material) {
        int amount = 0;
        for (ItemStack item : items) {
            if (item.getType() == material) {
                amount += item.getAmount();
            }
        }
        return amount;
    }
}
