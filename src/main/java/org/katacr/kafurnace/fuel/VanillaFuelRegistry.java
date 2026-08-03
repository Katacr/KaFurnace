package org.katacr.kafurnace.fuel;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;

/** 按服务端 Material 燃料声明提供跨版本原版燃烧时长。 */
public final class VanillaFuelRegistry implements FurnaceFuelRegistry {
    private final Map<Material, FuelSpec> fuels = new EnumMap<>(Material.class);

    /** 创建覆盖当前服务端全部原版燃料并保留岩浆桶容器的注册表。 */
    public VanillaFuelRegistry() {
        register("COAL", 80_000L);
        register("CHARCOAL", 80_000L);
        register("COAL_BLOCK", 800_000L);
        register("BLAZE_ROD", 120_000L);
        register("DRIED_KELP_BLOCK", 200_000L);
        register("STICK", 5_000L);
        register("BAMBOO", 2_500L);
        registerWithRemainder("LAVA_BUCKET", 1_000_000L, "BUCKET");

        for (Material material : Material.values()) {
            if (material.isFuel()) {
                fuels.putIfAbsent(material, new FuelSpec(inferBurnDuration(material.name()), null));
            }
        }
    }

    /** 查询一个燃料物品可提供的燃烧规则。 */
    @Override
    public Optional<FuelSpec> resolve(ItemStack fuel) {
        if (fuel == null || fuel.getAmount() <= 0 || fuel.getType() == Material.AIR) {
            return Optional.empty();
        }
        return Optional.ofNullable(fuels.get(fuel.getType()));
    }

    /** 按跨版本材料名注册无容器返还物的燃料。 */
    private void register(String materialName, long durationMillis) {
        Material material = Material.matchMaterial(materialName);
        if (material != null) {
            fuels.put(material, new FuelSpec(durationMillis, null));
        }
    }

    /** 按跨版本材料名注册带容器返还物的燃料。 */
    private void registerWithRemainder(String materialName, long durationMillis, String remainderName) {
        Material material = Material.matchMaterial(materialName);
        Material remainder = Material.matchMaterial(remainderName);
        if (material != null && remainder != null) {
            fuels.put(material, new FuelSpec(durationMillis, new ItemStack(remainder)));
        }
    }

    /** 按原版燃料类别推导毫秒时长，未知的新燃料使用一件半物品的保守基线。 */
    private long inferBurnDuration(String name) {
        if (name.endsWith("_BOAT") || name.endsWith("_CHEST_BOAT") || name.equals("BOAT")) {
            return 60_000L;
        }
        if (name.equals("SCAFFOLDING")) {
            return 20_000L;
        }
        if (name.endsWith("_SLAB")) {
            return 7_500L;
        }
        if (name.endsWith("_SWORD")
                || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL")
                || name.endsWith("_AXE")
                || name.endsWith("_HOE")
                || name.endsWith("_DOOR")
                || name.endsWith("_SIGN")) {
            return 10_000L;
        }
        if (name.endsWith("_SAPLING")
                || name.endsWith("_BUTTON")
                || name.endsWith("_WOOL")
                || name.equals("BOWL")
                || name.equals("DEAD_BUSH")
                || name.equals("AZALEA")
                || name.equals("FLOWERING_AZALEA")) {
            return 5_000L;
        }
        if (name.endsWith("_CARPET") || name.equals("MOSS_CARPET")) {
            return 3_350L;
        }
        return 15_000L;
    }
}
