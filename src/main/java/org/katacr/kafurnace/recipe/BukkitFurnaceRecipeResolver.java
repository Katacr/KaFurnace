package org.katacr.kafurnace.recipe;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.katacr.kafurnace.furnace.FurnaceRecipeResolver;
import org.katacr.kafurnace.furnace.FurnaceRecipeSpec;

/** 在插件启动时索引原版 FurnaceRecipe，供后台引擎稳定查询。 */
public final class BukkitFurnaceRecipeResolver implements FurnaceRecipeResolver {
    private final List<Entry> entries;

    /** 从当前 Bukkit 配方注册表创建不可变索引。 */
    public BukkitFurnaceRecipeResolver() {
        List<Entry> discovered = new ArrayList<>();
        Iterator<Recipe> iterator = Bukkit.recipeIterator();
        while (iterator.hasNext()) {
            Recipe recipe = iterator.next();
            if (recipe instanceof FurnaceRecipe furnaceRecipe) {
                RecipeChoice choice = furnaceRecipe.getInputChoice().clone();
                FurnaceRecipeSpec spec = new FurnaceRecipeSpec(
                        furnaceRecipe.getKey().toString(),
                        furnaceRecipe.getResult(),
                        Math.max(1L, furnaceRecipe.getCookingTime()) * 50L,
                        furnaceRecipe.getExperience()
                );
                discovered.add(new Entry(choice, spec));
            }
        }
        this.entries = List.copyOf(discovered);
    }

    /** 查找第一个接受给定完整 ItemStack 的原版熔炉配方。 */
    @Override
    public Optional<FurnaceRecipeSpec> resolve(ItemStack input) {
        if (input == null) {
            return Optional.empty();
        }
        return entries.stream()
                .filter(entry -> entry.choice().test(input))
                .map(Entry::spec)
                .findFirst();
    }

    /** 返回启动时发现的熔炉配方数量。 */
    public int size() {
        return entries.size();
    }

    /** 绑定一个 Bukkit 输入选择器与稳定领域配方。 */
    private record Entry(RecipeChoice choice, FurnaceRecipeSpec spec) {
    }
}
