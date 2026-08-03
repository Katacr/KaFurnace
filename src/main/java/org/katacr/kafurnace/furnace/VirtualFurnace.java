package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** 保存一个玩家个人虚拟熔炉的全部权威状态。 */
public final class VirtualFurnace {
    final UUID furnaceId;
    final UUID ownerId;
    final int furnaceIndex;
    FurnaceType type;
    FurnaceUpgradeState upgrades;
    FurnaceState state;
    ItemStack input;
    ItemStack fuel;
    ItemStack output;
    ItemStack processingResult;
    final List<ItemStack> additionalInputs = new ArrayList<>();
    final List<ItemStack> additionalFuels = new ArrayList<>();
    final List<ItemStack> additionalOutputs = new ArrayList<>();
    final List<Double> additionalOutputExperiences = new ArrayList<>();
    String recipeKey;
    int processingInputSlot;
    long cookProgressMillis;
    long cookDurationMillis;
    long burnRemainingMillis;
    long currentFuelDurationMillis;
    long lastAdvancedAt;
    long cycle;
    long settledCycle;
    long revision;
    long updatedAt;
    double processingExperiencePerItem;
    double outputExperience;
    long completedBatchCycle;
    long notifiedBatchCycle;

    /** 从已校验的数据副本建立可变的内存权威状态。 */
    private VirtualFurnace(FurnaceData data) {
        this.furnaceId = data.furnaceId();
        this.ownerId = data.ownerId();
        this.furnaceIndex = data.furnaceIndex();
        this.type = data.type();
        this.upgrades = data.upgrades();
        this.state = data.state();
        this.input = data.input();
        this.fuel = data.fuel();
        this.output = data.output();
        this.processingResult = data.processingResult();
        replaceAdditional(additionalInputs, data.additionalInputs());
        replaceAdditional(additionalFuels, data.additionalFuels());
        replaceAdditional(additionalOutputs, data.additionalOutputs());
        replaceExperiences(data.additionalOutputExperiences());
        this.recipeKey = data.recipeKey();
        this.processingInputSlot = data.processingInputSlot();
        this.cookProgressMillis = Math.max(0L, data.cookProgressMillis());
        this.cookDurationMillis = Math.max(0L, data.cookDurationMillis());
        this.burnRemainingMillis = Math.max(0L, data.burnRemainingMillis());
        this.currentFuelDurationMillis = Math.max(0L, data.currentFuelDurationMillis());
        this.lastAdvancedAt = data.lastAdvancedAt();
        this.cycle = Math.max(0L, data.cycle());
        this.settledCycle = Math.max(0L, data.settledCycle());
        this.revision = Math.max(0L, data.revision());
        this.updatedAt = data.updatedAt();
        this.processingExperiencePerItem = Math.max(0.0D, data.processingExperiencePerItem());
        this.outputExperience = Math.max(0.0D, data.outputExperience());
        this.completedBatchCycle = data.completedBatchCycle();
        this.notifiedBatchCycle = data.notifiedBatchCycle();
    }

    /** 创建一个没有物品的新个人虚拟熔炉。 */
    public static VirtualFurnace create(UUID ownerId, long now) {
        return create(ownerId, 1, FurnaceType.FURNACE, now);
    }

    /** 创建一个具有玩家内稳定序号和设备类型的新虚拟熔炉。 */
    public static VirtualFurnace create(UUID ownerId, int furnaceIndex, FurnaceType type, long now) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(type, "type");
        return new VirtualFurnace(new FurnaceData(
                UUID.randomUUID(), ownerId, FurnaceState.IDLE,
                null, null, null, null, null,
                0L, 0L, 0L, 0L, now,
                0L, 0L, 0L, now, 0.0D, 0.0D,
                type, furnaceIndex, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(), 0, 0L, 0L
        ));
    }

    /** 从数据库记录恢复虚拟熔炉。 */
    public static VirtualFurnace restore(FurnaceData data) {
        return new VirtualFurnace(Objects.requireNonNull(data, "data"));
    }

    /** 返回熔炉唯一标识。 */
    public UUID furnaceId() {
        return furnaceId;
    }

    /** 返回熔炉所有者。 */
    public UUID ownerId() {
        return ownerId;
    }

    /** 返回该熔炉在所有者列表中的稳定一基序号。 */
    public int furnaceIndex() {
        return furnaceIndex;
    }

    /** 返回当前烹饪设备类型。 */
    public FurnaceType type() {
        return type;
    }

    /** 返回当前持久化升级状态。 */
    public synchronized FurnaceUpgradeState upgrades() {
        return upgrades;
    }

    /** 原子替换后续升级系统提供的等级和离线能力状态。 */
    public synchronized void replaceUpgrades(FurnaceUpgradeState newUpgrades, long now) {
        upgrades = Objects.requireNonNull(newUpgrades, "newUpgrades");
        markChanged(now);
    }

    /** 在调用方确认熔炉为空后切换设备类型并清除旧配方进度。 */
    public synchronized void changeType(FurnaceType newType, long now) {
        type = Objects.requireNonNull(newType, "newType");
        resetCook();
        state = FurnaceState.IDLE;
        markChanged(now);
    }

    /** 判断全部物品槽和当前燃烧时间是否都为空。 */
    public synchronized boolean isCompletelyEmpty() {
        return FurnaceItems.isEmpty(input)
                && FurnaceItems.isEmpty(fuel)
                && FurnaceItems.isEmpty(output)
                && allEmpty(additionalInputs)
                && allEmpty(additionalFuels)
                && allEmpty(additionalOutputs)
                && burnRemainingMillis <= 0L;
    }

    /** 返回熔炉是否已经处于无需重复推进的离线暂停状态。 */
    public synchronized boolean isPausedOffline() {
        return state == FurnaceState.PAUSED_OFFLINE;
    }

    /** 替换可见原料槽；引擎会在下次推进时取消不再匹配的旧配方进度。 */
    public synchronized void replaceInput(ItemStack newInput, long now) {
        replaceInput(0, newInput, now);
    }

    /** 替换指定逻辑原料槽并增加修订号。 */
    public synchronized void replaceInput(int slotIndex, ItemStack newInput, long now) {
        setInput(slotIndex, newInput);
        markChanged(now);
    }

    /** 替换未点燃的燃料储备，不影响已经开始的燃烧时间。 */
    public synchronized void replaceFuel(ItemStack newFuel, long now) {
        replaceFuel(0, newFuel, now);
    }

    /** 替换指定逻辑燃料槽，不影响已经点燃的燃烧时间。 */
    public synchronized void replaceFuel(int slotIndex, ItemStack newFuel, long now) {
        setFuel(slotIndex, newFuel);
        markChanged(now);
    }

    /** 从结果槽取出指定数量，并按比例分配已累积经验。 */
    public synchronized Optional<FurnaceExtraction> extractOutput(int requestedAmount, long now) {
        return extractOutput(0, requestedAmount, now);
    }

    /** 从指定逻辑产物槽提取物品，并按全炉累积经验比例分配经验。 */
    public synchronized Optional<FurnaceExtraction> extractOutput(int slotIndex, int requestedAmount, long now) {
        ItemStack selected = outputAt(slotIndex);
        if (FurnaceItems.isEmpty(selected) || requestedAmount <= 0) {
            return Optional.empty();
        }
        int originalAmount = selected.getAmount();
        int extractedAmount = Math.min(requestedAmount, originalAmount);
        extractedAmount = Math.min(extractedAmount, selected.getAmount());
        ItemStack extracted = selected.clone();
        extracted.setAmount(extractedAmount);
        double slotExperience = outputExperienceAt(slotIndex);
        double extractedExperience = slotExperience * extractedAmount / originalAmount;
        setOutput(slotIndex, FurnaceItems.subtract(selected, extractedAmount));
        setOutputExperience(slotIndex, Math.max(0.0D, slotExperience - extractedExperience));
        markChanged(now);
        return Optional.of(new FurnaceExtraction(extracted, extractedExperience));
    }

    /**
     * 在显示副本无法从玩家背包收回时，从虚拟槽位扣除同类物品作为守恒兜底。
     * 返回实际扣除数量；正常点击事务不会调用此方法。
     */
    public synchronized int forfeitDisplayedItem(ItemStack requested, int requestedAmount, long now) {
        if (FurnaceItems.isEmpty(requested) || requestedAmount <= 0) {
            return 0;
        }
        int remaining = requestedAmount;
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL && remaining > 0; index++) {
            int removed = Math.min(remaining, similarAmount(inputAt(index), requested));
            if (removed > 0) {
                setInput(index, FurnaceItems.subtract(inputAt(index), removed));
            }
            remaining -= removed;
        }
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL && remaining > 0; index++) {
            int removed = Math.min(remaining, similarAmount(fuelAt(index), requested));
            if (removed > 0) {
                setFuel(index, FurnaceItems.subtract(fuelAt(index), removed));
            }
            remaining -= removed;
        }
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL && remaining > 0; index++) {
            ItemStack selectedOutput = outputAt(index);
            int originalOutputAmount = FurnaceItems.isEmpty(selectedOutput) ? 0 : selectedOutput.getAmount();
            int removed = Math.min(remaining, similarAmount(selectedOutput, requested));
            if (removed > 0) {
                double slotExperience = outputExperienceAt(index);
                setOutput(index, FurnaceItems.subtract(selectedOutput, removed));
                setOutputExperience(
                        index,
                        Math.max(0.0D, slotExperience - slotExperience * removed / originalOutputAmount)
                );
            }
            remaining -= removed;
        }

        int forfeited = requestedAmount - remaining;
        if (forfeited > 0) {
            markChanged(now);
        }
        return forfeited;
    }

    /** 返回线程安全的只读运行快照。 */
    public synchronized FurnaceSnapshot snapshot() {
        double cook = cookDurationMillis <= 0L ? 0.0D : (double) cookProgressMillis / cookDurationMillis;
        double burn = currentFuelDurationMillis <= 0L ? 0.0D : (double) burnRemainingMillis / currentFuelDurationMillis;
        return new FurnaceSnapshot(
                furnaceId, ownerId, state, input, fuel, output,
                revision, cook, burn,
                cookProgressMillis, cookDurationMillis,
                burnRemainingMillis, currentFuelDurationMillis,
                cycle, type, furnaceIndex, upgrades,
                additionalInputs, additionalFuels, additionalOutputs,
                processingInputSlot, completedBatchCycle, notifiedBatchCycle
        );
    }

    /** 返回线程安全的完整持久化副本。 */
    public synchronized FurnaceData data() {
        return new FurnaceData(
                furnaceId, ownerId, state, input, fuel, output,
                processingResult, recipeKey,
                cookProgressMillis, cookDurationMillis,
                burnRemainingMillis, currentFuelDurationMillis,
                lastAdvancedAt, cycle, settledCycle, revision, updatedAt,
                processingExperiencePerItem, outputExperience, type, furnaceIndex, upgrades,
                additionalInputs, additionalFuels, additionalOutputs,
                additionalOutputExperiences,
                processingInputSlot, completedBatchCycle, notifiedBatchCycle
        );
    }

    /** 在关键数据库写入失败时恢复同一熔炉操作前的完整权威状态。 */
    public synchronized void restoreData(FurnaceData data) {
        Objects.requireNonNull(data, "data");
        if (!furnaceId.equals(data.furnaceId())
                || !ownerId.equals(data.ownerId())
                || furnaceIndex != data.furnaceIndex()) {
            throw new IllegalArgumentException("restored data does not identify the same furnace");
        }
        type = data.type();
        upgrades = data.upgrades();
        state = data.state();
        input = data.input();
        fuel = data.fuel();
        output = data.output();
        processingResult = data.processingResult();
        replaceAdditional(additionalInputs, data.additionalInputs());
        replaceAdditional(additionalFuels, data.additionalFuels());
        replaceAdditional(additionalOutputs, data.additionalOutputs());
        replaceExperiences(data.additionalOutputExperiences());
        recipeKey = data.recipeKey();
        processingInputSlot = data.processingInputSlot();
        cookProgressMillis = data.cookProgressMillis();
        cookDurationMillis = data.cookDurationMillis();
        burnRemainingMillis = data.burnRemainingMillis();
        currentFuelDurationMillis = data.currentFuelDurationMillis();
        lastAdvancedAt = data.lastAdvancedAt();
        cycle = data.cycle();
        settledCycle = data.settledCycle();
        revision = data.revision();
        updatedAt = data.updatedAt();
        processingExperiencePerItem = data.processingExperiencePerItem();
        outputExperience = data.outputExperience();
        completedBatchCycle = data.completedBatchCycle();
        notifiedBatchCycle = data.notifiedBatchCycle();
    }

    /** 清除已结算或失效的加工轮次；仅由持有对象监视器的同包引擎调用。 */
    void resetCook() {
        processingResult = null;
        recipeKey = null;
        cookProgressMillis = 0L;
        cookDurationMillis = 0L;
        processingExperiencePerItem = 0.0D;
        processingInputSlot = 0;
    }

    /** 增加修订号并记录变更时间；仅在对象事务边界内调用。 */
    void markChanged(long now) {
        revision++;
        updatedAt = now;
    }

    /** 返回槽位中与请求物品相似的数量，不相似时返回零。 */
    private int similarAmount(ItemStack slot, ItemStack requested) {
        return FurnaceItems.isEmpty(slot) || !slot.isSimilar(requested) ? 0 : slot.getAmount();
    }

    /** 返回指定逻辑原料槽；调用方必须持有熔炉监视器。 */
    ItemStack inputAt(int slotIndex) {
        return slotIndex == 0 ? input : additionalInputs.get(slotIndex - 1);
    }

    /** 替换指定逻辑原料槽；调用方必须持有熔炉监视器。 */
    void setInput(int slotIndex, ItemStack item) {
        requireSlotIndex(slotIndex);
        if (slotIndex == 0) {
            input = FurnaceItems.copy(item);
        } else {
            additionalInputs.set(slotIndex - 1, FurnaceItems.copy(item));
        }
    }

    /** 返回指定逻辑燃料槽；调用方必须持有熔炉监视器。 */
    ItemStack fuelAt(int slotIndex) {
        return slotIndex == 0 ? fuel : additionalFuels.get(slotIndex - 1);
    }

    /** 替换指定逻辑燃料槽；调用方必须持有熔炉监视器。 */
    void setFuel(int slotIndex, ItemStack item) {
        requireSlotIndex(slotIndex);
        if (slotIndex == 0) {
            fuel = FurnaceItems.copy(item);
        } else {
            additionalFuels.set(slotIndex - 1, FurnaceItems.copy(item));
        }
    }

    /** 返回指定逻辑产物槽；调用方必须持有熔炉监视器。 */
    ItemStack outputAt(int slotIndex) {
        return slotIndex == 0 ? output : additionalOutputs.get(slotIndex - 1);
    }

    /** 替换指定逻辑产物槽；调用方必须持有熔炉监视器。 */
    void setOutput(int slotIndex, ItemStack item) {
        requireSlotIndex(slotIndex);
        if (slotIndex == 0) {
            output = FurnaceItems.copy(item);
        } else {
            additionalOutputs.set(slotIndex - 1, FurnaceItems.copy(item));
        }
    }

    /** 返回指定逻辑输出槽累积的经验。 */
    double outputExperienceAt(int slotIndex) {
        requireSlotIndex(slotIndex);
        return slotIndex == 0 ? outputExperience : additionalOutputExperiences.get(slotIndex - 1);
    }

    /** 替换指定逻辑输出槽的累积经验。 */
    void setOutputExperience(int slotIndex, double experience) {
        requireSlotIndex(slotIndex);
        double safe = Math.max(0.0D, experience);
        if (slotIndex == 0) {
            outputExperience = safe;
        } else {
            additionalOutputExperiences.set(slotIndex - 1, safe);
        }
    }

    /** 返回六个原料槽的当前副本列表。 */
    List<ItemStack> inputs() {
        return combined(input, additionalInputs);
    }

    /** 返回六个燃料槽的当前副本列表。 */
    List<ItemStack> fuels() {
        return combined(fuel, additionalFuels);
    }

    /** 返回六个产物槽的当前副本列表。 */
    List<ItemStack> outputs() {
        return combined(output, additionalOutputs);
    }

    /** 使用固定五个额外位置替换一个多槽列表。 */
    private static void replaceAdditional(List<ItemStack> target, List<ItemStack> source) {
        target.clear();
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL - 1; index++) {
            target.add(index < source.size() ? FurnaceItems.copy(source.get(index)) : null);
        }
    }

    /** 使用数据快照替换五个额外输出槽经验值。 */
    private void replaceExperiences(List<Double> source) {
        additionalOutputExperiences.clear();
        for (int index = 0; index < FurnaceUpgradeState.MAX_LEVEL - 1; index++) {
            additionalOutputExperiences.add(index < source.size() ? source.get(index) : 0.0D);
        }
    }

    /** 合并主槽和额外槽位并复制物品。 */
    private static List<ItemStack> combined(ItemStack primary, List<ItemStack> additional) {
        List<ItemStack> result = new ArrayList<>(FurnaceUpgradeState.MAX_LEVEL);
        result.add(FurnaceItems.copy(primary));
        additional.forEach(item -> result.add(FurnaceItems.copy(item)));
        return result;
    }

    /** 判断一个额外槽位列表是否完全为空。 */
    private static boolean allEmpty(List<ItemStack> items) {
        return items.stream().allMatch(FurnaceItems::isEmpty);
    }

    /** 拒绝超出六个物理槽位的索引。 */
    private static void requireSlotIndex(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= FurnaceUpgradeState.MAX_LEVEL) {
            throw new IllegalArgumentException("slotIndex must be between 0 and 5");
        }
    }
}
