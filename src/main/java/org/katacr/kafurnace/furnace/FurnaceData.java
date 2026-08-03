package org.katacr.kafurnace.furnace;

import java.util.List;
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
        ItemStack processingResult,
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
        double processingExperiencePerItem,
        double outputExperience,
        FurnaceType type,
        int furnaceIndex,
        FurnaceUpgradeState upgrades,
        List<ItemStack> additionalInputs,
        List<ItemStack> additionalFuels,
        List<ItemStack> additionalOutputs,
        List<Double> additionalOutputExperiences,
        int processingInputSlot,
        long completedBatchCycle,
        long notifiedBatchCycle
) {
    /** 校验标识、槽位和批次字段，并深复制所有物品数据。 */
    public FurnaceData {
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
        processingResult = FurnaceItems.copy(processingResult);
        additionalInputs = copyAdditional(additionalInputs, "additionalInputs");
        additionalFuels = copyAdditional(additionalFuels, "additionalFuels");
        additionalOutputs = copyAdditional(additionalOutputs, "additionalOutputs");
        additionalOutputExperiences = copyExperiences(additionalOutputExperiences);
        if (processingInputSlot < 0 || processingInputSlot >= FurnaceUpgradeState.MAX_LEVEL) {
            throw new IllegalArgumentException("processingInputSlot must be between 0 and 5");
        }
        completedBatchCycle = Math.max(0L, completedBatchCycle);
        notifiedBatchCycle = Math.max(0L, notifiedBatchCycle);
    }

    /** 返回六个逻辑原料槽的隔离副本，第一个元素是主槽。 */
    public List<ItemStack> inputs() {
        return combine(input, additionalInputs);
    }

    /** 返回六个逻辑燃料槽的隔离副本，第一个元素是主槽。 */
    public List<ItemStack> fuels() {
        return combine(fuel, additionalFuels);
    }

    /** 返回六个逻辑产物槽的隔离副本，第一个元素是主槽。 */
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

    /** 返回当前轮次完成后应生成的稳定产物副本。 */
    @Override
    public ItemStack processingResult() {
        return FurnaceItems.copy(processingResult);
    }

    /** 深复制额外槽位列表并固定为五个位置。 */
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

    /** 合并主槽和五个额外槽位，并深复制所有物品。 */
    private static List<ItemStack> combine(ItemStack primary, List<ItemStack> additional) {
        java.util.ArrayList<ItemStack> combined = new java.util.ArrayList<>(FurnaceUpgradeState.MAX_LEVEL);
        combined.add(FurnaceItems.copy(primary));
        additional.forEach(item -> combined.add(FurnaceItems.copy(item)));
        return java.util.Collections.unmodifiableList(combined);
    }

    /** 深复制并固定五个额外输出槽经验值。 */
    private static List<Double> copyExperiences(List<Double> source) {
        Objects.requireNonNull(source, "additionalOutputExperiences");
        if (source.size() > FurnaceUpgradeState.MAX_LEVEL - 1) {
            throw new IllegalArgumentException("additionalOutputExperiences contains more than five slots");
        }
        java.util.ArrayList<Double> copy = new java.util.ArrayList<>();
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL - 1; index++) {
            double value = index < source.size() && source.get(index) != null ? source.get(index) : 0.0D;
            if (!Double.isFinite(value) || value < 0.0D) {
                throw new IllegalArgumentException("additional output experience must be finite and non-negative");
            }
            copy.add(value);
        }
        return java.util.Collections.unmodifiableList(copy);
    }
}
