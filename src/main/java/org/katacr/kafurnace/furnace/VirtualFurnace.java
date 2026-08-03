package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** 保存一个玩家个人虚拟熔炉的全部权威状态。 */
public final class VirtualFurnace {
    final UUID furnaceId;
    final UUID ownerId;
    FurnaceState state;
    ItemStack input;
    ItemStack fuel;
    ItemStack output;
    String recipeKey;
    long cookProgressMillis;
    long cookDurationMillis;
    long burnRemainingMillis;
    long currentFuelDurationMillis;
    long lastAdvancedAt;
    long cycle;
    long settledCycle;
    long revision;
    long updatedAt;
    double outputExperience;

    /** 从已校验的数据副本建立可变的内存权威状态。 */
    private VirtualFurnace(FurnaceData data) {
        this.furnaceId = data.furnaceId();
        this.ownerId = data.ownerId();
        this.state = data.state();
        this.input = data.input();
        this.fuel = data.fuel();
        this.output = data.output();
        this.recipeKey = data.recipeKey();
        this.cookProgressMillis = Math.max(0L, data.cookProgressMillis());
        this.cookDurationMillis = Math.max(0L, data.cookDurationMillis());
        this.burnRemainingMillis = Math.max(0L, data.burnRemainingMillis());
        this.currentFuelDurationMillis = Math.max(0L, data.currentFuelDurationMillis());
        this.lastAdvancedAt = data.lastAdvancedAt();
        this.cycle = Math.max(0L, data.cycle());
        this.settledCycle = Math.max(0L, data.settledCycle());
        this.revision = Math.max(0L, data.revision());
        this.updatedAt = data.updatedAt();
        this.outputExperience = Math.max(0.0D, data.outputExperience());
    }

    /** 创建一个没有物品的新个人虚拟熔炉。 */
    public static VirtualFurnace create(UUID ownerId, long now) {
        Objects.requireNonNull(ownerId, "ownerId");
        return new VirtualFurnace(new FurnaceData(
                UUID.randomUUID(), ownerId, FurnaceState.IDLE,
                null, null, null, null,
                0L, 0L, 0L, 0L, now,
                0L, 0L, 0L, now, 0.0D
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

    /** 替换原料槽；物品签名变化时立即重置当前加工周期。 */
    public synchronized void replaceInput(ItemStack newInput, long now) {
        ItemStack normalized = FurnaceItems.copy(newInput);
        boolean signatureChanged = !FurnaceItems.sameSignature(input, normalized);
        input = normalized;
        if (signatureChanged) {
            resetCook();
        }
        markChanged(now);
    }

    /** 替换未点燃的燃料储备，不影响已经开始的燃烧时间。 */
    public synchronized void replaceFuel(ItemStack newFuel, long now) {
        fuel = FurnaceItems.copy(newFuel);
        markChanged(now);
    }

    /** 从结果槽取出指定数量，并按比例分配已累积经验。 */
    public synchronized Optional<FurnaceExtraction> extractOutput(int requestedAmount, long now) {
        if (FurnaceItems.isEmpty(output) || requestedAmount <= 0) {
            return Optional.empty();
        }
        int originalAmount = output.getAmount();
        int extractedAmount = Math.min(requestedAmount, originalAmount);
        ItemStack extracted = output.clone();
        extracted.setAmount(extractedAmount);
        double extractedExperience = outputExperience * extractedAmount / originalAmount;
        output = FurnaceItems.subtract(output, extractedAmount);
        outputExperience = Math.max(0.0D, outputExperience - extractedExperience);
        if (FurnaceItems.isEmpty(output)) {
            outputExperience = 0.0D;
        }
        markChanged(now);
        return Optional.of(new FurnaceExtraction(extracted, extractedExperience));
    }

    /** 返回线程安全的只读运行快照。 */
    public synchronized FurnaceSnapshot snapshot() {
        double cook = cookDurationMillis <= 0L ? 0.0D : (double) cookProgressMillis / cookDurationMillis;
        double burn = currentFuelDurationMillis <= 0L ? 0.0D : (double) burnRemainingMillis / currentFuelDurationMillis;
        return new FurnaceSnapshot(
                furnaceId, ownerId, state, input, fuel, output,
                revision, cook, burn, cycle
        );
    }

    /** 返回线程安全的完整持久化副本。 */
    public synchronized FurnaceData data() {
        return new FurnaceData(
                furnaceId, ownerId, state, input, fuel, output, recipeKey,
                cookProgressMillis, cookDurationMillis,
                burnRemainingMillis, currentFuelDurationMillis,
                lastAdvancedAt, cycle, settledCycle, revision, updatedAt,
                outputExperience
        );
    }

    /** 清除当前配方和加工进度；仅由持有对象监视器的同包引擎调用。 */
    void resetCook() {
        recipeKey = null;
        cookProgressMillis = 0L;
        cookDurationMillis = 0L;
    }

    /** 增加修订号并记录变更时间；仅在对象事务边界内调用。 */
    void markChanged(long now) {
        revision++;
        updatedAt = now;
    }
}
