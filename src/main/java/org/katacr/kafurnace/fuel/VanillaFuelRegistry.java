package org.katacr.kafurnace.fuel;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;

/** 提供第一版 DEMO 使用的跨版本常见原版燃料规则。 */
public final class VanillaFuelRegistry implements FurnaceFuelRegistry {
    private final Map<Material, FuelSpec> fuels = new EnumMap<>(Material.class);

    /** 创建包含煤炭、木制燃料、岩浆桶等常见规则的注册表。 */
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
            String name = material.name();
            if (name.endsWith("_LOG")
                    || name.endsWith("_WOOD")
                    || name.endsWith("_STEM")
                    || name.endsWith("_HYPHAE")
                    || name.endsWith("_PLANKS")) {
                fuels.putIfAbsent(material, new FuelSpec(15_000L, null));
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
}
