package org.katacr.kafurnace.recipe;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.SmokingRecipe;
import org.katacr.kafurnace.furnace.FurnaceRecipeResolver;
import org.katacr.kafurnace.furnace.FurnaceRecipeSpec;
import org.katacr.kafurnace.furnace.FurnaceType;

/** 在插件启动时按设备类型索引三种原版烹饪配方。 */
public final class BukkitFurnaceRecipeResolver implements FurnaceRecipeResolver {
    private final Map<FurnaceType, List<Entry>> entries;

    /** 从当前 Bukkit 配方注册表创建不可变索引。 */
    public BukkitFurnaceRecipeResolver() {
        Map<FurnaceType, List<Entry>> discovered = new EnumMap<>(FurnaceType.class);
        for (FurnaceType type : FurnaceType.values()) {
            discovered.put(type, new ArrayList<>());
        }
        Iterator<Recipe> iterator = Bukkit.recipeIterator();
        while (iterator.hasNext()) {
            Recipe recipe = iterator.next();
            if (recipe instanceof FurnaceRecipe furnaceRecipe) {
                discovered.get(FurnaceType.FURNACE).add(entry(furnaceRecipe));
            } else if (recipe instanceof BlastingRecipe blastingRecipe) {
                discovered.get(FurnaceType.BLAST_FURNACE).add(entry(blastingRecipe));
            } else if (recipe instanceof SmokingRecipe smokingRecipe) {
                discovered.get(FurnaceType.SMOKER).add(entry(smokingRecipe));
            }
        }
        Map<FurnaceType, List<Entry>> immutable = new EnumMap<>(FurnaceType.class);
        discovered.forEach((type, values) -> immutable.put(type, List.copyOf(values)));
        this.entries = Map.copyOf(immutable);
    }

    /** 只在指定设备类型的原版配方索引中查找输入。 */
    @Override
    public Optional<FurnaceRecipeSpec> resolve(FurnaceType type, ItemStack input) {
        if (input == null) {
            return Optional.empty();
        }
        return entries.getOrDefault(type, List.of()).stream()
                .filter(entry -> entry.choice().test(input))
                .map(Entry::spec)
                .findFirst();
    }

    /** 返回启动时发现的熔炉配方数量。 */
    public int size() {
        return entries.values().stream().mapToInt(List::size).sum();
    }

    /** 返回指定设备类型在启动时发现的配方数量。 */
    public int size(FurnaceType type) {
        return entries.getOrDefault(type, List.of()).size();
    }

    /** 把 Bukkit 烹饪配方复制成不依赖注册表后续变化的稳定条目。 */
    private Entry entry(CookingRecipe<?> recipe) {
        return new Entry(
                recipe.getInputChoice().clone(),
                new FurnaceRecipeSpec(
                        recipe.getKey().toString(),
                        recipe.getResult(),
                        Math.max(1L, recipe.getCookingTime()) * 50L,
                        recipe.getExperience()
                )
        );
    }

    /** 绑定一个 Bukkit 输入选择器与稳定领域配方。 */
    private record Entry(RecipeChoice choice, FurnaceRecipeSpec spec) {
    }
}
