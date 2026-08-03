package org.katacr.kafurnace.furnace;

import java.util.Objects;
import org.bukkit.inventory.ItemStack;

/** 保存核心引擎执行一次熔炼所需的稳定配方数据。 */
public record FurnaceRecipeSpec(
        String key,
        ItemStack result,
        long cookDurationMillis,
        float experiencePerItem
) {
    /** 校验配方关键字段并保存产物隔离副本。 */
    public FurnaceRecipeSpec {
        Objects.requireNonNull(key, "key");
        result = Objects.requireNonNull(result, "result").clone();
        if (cookDurationMillis <= 0L) {
            throw new IllegalArgumentException("cookDurationMillis must be positive");
        }
        if (experiencePerItem < 0.0F) {
            throw new IllegalArgumentException("experiencePerItem must not be negative");
        }
    }

    /** 返回隔离于注册表内部对象的配方产物副本。 */
    @Override
    public ItemStack result() {
        return result.clone();
    }
}
