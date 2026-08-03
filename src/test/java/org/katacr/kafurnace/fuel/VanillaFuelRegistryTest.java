package org.katacr.kafurnace.fuel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证服务端声明的原版燃料均可进入虚拟燃料槽并使用对应类别时长。 */
class VanillaFuelRegistryTest {
    /** 初始化 ItemStack 和 Material 燃料判断所需的最小 Bukkit 环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证当前 Spigot 1.16.5 API 声明的全部燃料都有虚拟燃炉规则。 */
    @Test
    void coversEveryFuelDeclaredByServerApi() {
        VanillaFuelRegistry registry = new VanillaFuelRegistry();

        assertTrue(Arrays.stream(Material.values())
                .filter(Material::isFuel)
                .allMatch(material -> registry.resolve(new ItemStack(material)).isPresent()));
    }

    /** 验证此前缺失的台阶、楼梯、工作台和木制工具使用原版类别时长。 */
    @Test
    void assignsDurationsToCommonWoodenFuelCategories() {
        VanillaFuelRegistry registry = new VanillaFuelRegistry();

        assertDuration(registry, Material.OAK_SLAB, 7_500L);
        assertDuration(registry, Material.OAK_STAIRS, 15_000L);
        assertDuration(registry, Material.CRAFTING_TABLE, 15_000L);
        assertDuration(registry, Material.WOODEN_PICKAXE, 10_000L);
    }

    /** 解析指定材料并断言一个燃料物品的毫秒时长。 */
    private void assertDuration(VanillaFuelRegistry registry, Material material, long expected) {
        FuelSpec fuel = registry.resolve(new ItemStack(material)).orElseThrow();
        assertEquals(expected, fuel.burnDurationMillis());
    }
}
