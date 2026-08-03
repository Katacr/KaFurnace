package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** 向 GUI 与外部 API 暴露不可变的虚拟熔炉只读快照。 */
public record FurnaceSnapshot(
        UUID furnaceId,
        UUID ownerId,
        FurnaceState state,
        ItemStack input,
        ItemStack fuel,
        ItemStack output,
        long revision,
        double cookProgress,
        double burnProgress,
        long cycle
) {
    /** 校验快照标识、复制物品并规范化两个显示进度。 */
    public FurnaceSnapshot {
        Objects.requireNonNull(furnaceId, "furnaceId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(state, "state");
        input = FurnaceItems.copy(input);
        fuel = FurnaceItems.copy(fuel);
        output = FurnaceItems.copy(output);
        cookProgress = clamp(cookProgress);
        burnProgress = clamp(burnProgress);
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

    /** 将显示进度限制在客户端接受的零到一范围。 */
    private static double clamp(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}
