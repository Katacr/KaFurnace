package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** 表示可安全交给持久化线程的完整虚拟熔炉数据副本。 */
public record FurnaceData(
        UUID furnaceId,
        UUID ownerId,
        FurnaceState state,
        ItemStack input,
        ItemStack fuel,
        ItemStack output,
        String recipeKey,
        long cookProgressMillis,
        long cookDurationMillis,
        long burnRemainingMillis,
        long currentFuelDurationMillis,
        long lastAdvancedAt,
        long cycle,
        long settledCycle,
        long revision,
        long updatedAt,
        double outputExperience
) {
    /** 校验必填标识并复制三个虚拟槽位，隔离持久化线程。 */
    public FurnaceData {
        Objects.requireNonNull(furnaceId, "furnaceId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(state, "state");
        input = FurnaceItems.copy(input);
        fuel = FurnaceItems.copy(fuel);
        output = FurnaceItems.copy(output);
    }

    /** 返回原料副本。 */
    @Override
    public ItemStack input() {
        return FurnaceItems.copy(input);
    }

    /** 返回燃料副本。 */
    @Override
    public ItemStack fuel() {
        return FurnaceItems.copy(fuel);
    }

    /** 返回产物副本。 */
    @Override
    public ItemStack output() {
        return FurnaceItems.copy(output);
    }
}
