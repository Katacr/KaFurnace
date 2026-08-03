package org.katacr.kafurnace.furnace;

import java.util.List;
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
        long cookElapsedMillis,
        long cookTotalMillis,
        long burnRemainingMillis,
        long burnTotalMillis,
        long cycle,
        FurnaceType type,
        int furnaceIndex,
        FurnaceUpgradeState upgrades,
        List<ItemStack> additionalInputs,
        List<ItemStack> additionalFuels,
        List<ItemStack> additionalOutputs,
        int processingInputSlot,
        long completedBatchCycle,
        long notifiedBatchCycle
) {
    /** 校验快照标识、复制物品并规范化进度、时间和批次字段。 */
    public FurnaceSnapshot {
        Objects.requireNonNull(furnaceId, "furnaceId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(upgrades, "upgrades");
        if (furnaceIndex <= 0) {
            throw new IllegalArgumentException("furnaceIndex must be positive");
        }
        input = FurnaceItems.copy(input);
        fuel = FurnaceItems.copy(fuel);
        output = FurnaceItems.copy(output);
        additionalInputs = copyAdditional(additionalInputs, "additionalInputs");
        additionalFuels = copyAdditional(additionalFuels, "additionalFuels");
        additionalOutputs = copyAdditional(additionalOutputs, "additionalOutputs");
        if (processingInputSlot < 0 || processingInputSlot >= FurnaceUpgradeState.MAX_LEVEL) {
            throw new IllegalArgumentException("processingInputSlot must be between 0 and 5");
        }
        completedBatchCycle = Math.max(0L, completedBatchCycle);
        notifiedBatchCycle = Math.max(0L, notifiedBatchCycle);
        cookProgress = clamp(cookProgress);
        burnProgress = clamp(burnProgress);
        cookTotalMillis = Math.max(0L, cookTotalMillis);
        cookElapsedMillis = clampTime(cookElapsedMillis, cookTotalMillis);
        burnTotalMillis = Math.max(0L, burnTotalMillis);
        burnRemainingMillis = clampTime(burnRemainingMillis, burnTotalMillis);
    }

    /** 返回六个逻辑原料槽的隔离副本。 */
    public List<ItemStack> inputs() {
        return combine(input, additionalInputs);
    }

    /** 返回六个逻辑燃料槽的隔离副本。 */
    public List<ItemStack> fuels() {
        return combine(fuel, additionalFuels);
    }

    /** 返回六个逻辑产物槽的隔离副本。 */
    public List<ItemStack> outputs() {
        return combine(output, additionalOutputs);
    }

    /** 返回原料主槽副本。 */
    @Override
    public ItemStack input() {
        return FurnaceItems.copy(input);
    }

    /** 返回燃料主槽副本。 */
    @Override
    public ItemStack fuel() {
        return FurnaceItems.copy(fuel);
    }

    /** 返回产物主槽副本。 */
    @Override
    public ItemStack output() {
        return FurnaceItems.copy(output);
    }

    /** 返回当前轮熔炼尚未经过的毫秒数。 */
    public long cookRemainingMillis() {
        return Math.max(0L, cookTotalMillis - cookElapsedMillis);
    }

    /** 返回当前已点燃燃料已经燃烧的毫秒数。 */
    public long burnElapsedMillis() {
        return Math.max(0L, burnTotalMillis - burnRemainingMillis);
    }

    /** 深复制并固定五个额外槽位。 */
    private static List<ItemStack> copyAdditional(List<ItemStack> source, String name) {
        Objects.requireNonNull(source, name);
        if (source.size() > FurnaceUpgradeState.MAX_LEVEL - 1) {
            throw new IllegalArgumentException(name + " contains more than five slots");
        }
        java.util.ArrayList<ItemStack> copy = new java.util.ArrayList<>();
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL - 1; index++) {
            copy.add(index < source.size() ? FurnaceItems.copy(source.get(index)) : null);
        }
        return java.util.Collections.unmodifiableList(copy);
    }

    /** 合并主槽与额外槽位并复制物品。 */
    private static List<ItemStack> combine(ItemStack primary, List<ItemStack> additional) {
        java.util.ArrayList<ItemStack> combined = new java.util.ArrayList<>(FurnaceUpgradeState.MAX_LEVEL);
        combined.add(FurnaceItems.copy(primary));
        additional.forEach(item -> combined.add(FurnaceItems.copy(item)));
        return java.util.Collections.unmodifiableList(combined);
    }

    /** 将显示进度限制在客户端接受的零到一范围。 */
    private static double clamp(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    /** 将时间限制在零到对应总时长范围内。 */
    private static long clampTime(long value, long total) {
        return Math.max(0L, Math.min(total, value));
    }
}
