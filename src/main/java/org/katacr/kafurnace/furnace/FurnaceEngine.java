package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/** 使用墙上时钟推进燃烧、加工、输出阻塞和离线暂停状态。 */
public final class FurnaceEngine {
    private final FurnaceRecipeResolver recipes;
    private final FurnaceFuelRegistry fuels;
    private final int maxSettlementsPerAdvance;
    private final FurnaceUpgradeEffects upgradeEffects;

    /** 创建使用指定配方、燃料规则和单次结算上限的熔炉引擎。 */
    public FurnaceEngine(FurnaceRecipeResolver recipes, FurnaceFuelRegistry fuels, int maxSettlementsPerAdvance) {
        this(recipes, fuels, maxSettlementsPerAdvance, FurnaceUpgradeEffects.NONE);
    }

    /** 创建额外应用可热重载升级倍率的绝对时间引擎。 */
    public FurnaceEngine(
            FurnaceRecipeResolver recipes,
            FurnaceFuelRegistry fuels,
            int maxSettlementsPerAdvance,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        this.recipes = Objects.requireNonNull(recipes, "recipes");
        this.fuels = Objects.requireNonNull(fuels, "fuels");
        this.upgradeEffects = Objects.requireNonNull(upgradeEffects, "upgradeEffects");
        if (maxSettlementsPerAdvance <= 0) {
            throw new IllegalArgumentException("maxSettlementsPerAdvance must be positive");
        }
        this.maxSettlementsPerAdvance = maxSettlementsPerAdvance;
    }

    /** 将熔炉推进到给定绝对时间，并根据所有者在线状态暂停或恢复。 */
    public boolean advance(VirtualFurnace furnace, long now, boolean ownerOnline) {
        Objects.requireNonNull(furnace, "furnace");
        synchronized (furnace) {
            long revisionBefore = furnace.revision;
            if (!ownerOnline && !furnace.upgrades.offlineSmeltingEnabled()) {
                if (furnace.state != FurnaceState.PAUSED_OFFLINE) {
                    advanceActive(furnace, now);
                    furnace.state = FurnaceState.PAUSED_OFFLINE;
                    furnace.lastAdvancedAt = now;
                    furnace.markChanged(now);
                }
                return furnace.revision != revisionBefore;
            }

            if (furnace.state == FurnaceState.PAUSED_OFFLINE) {
                furnace.state = FurnaceState.IDLE;
                furnace.lastAdvancedAt = now;
                furnace.markChanged(now);
            }
            advanceActive(furnace, now);
            return furnace.revision != revisionBefore;
        }
    }

    /** 恢复数据库记录时直接切换为离线暂停，不补算无法确认的停机时间。 */
    public boolean rebaseAsOffline(VirtualFurnace furnace, long now) {
        Objects.requireNonNull(furnace, "furnace");
        synchronized (furnace) {
            if (furnace.upgrades.offlineSmeltingEnabled()) {
                long revisionBefore = furnace.revision;
                advanceActive(furnace, now);
                return furnace.revision != revisionBefore;
            }
            if (furnace.state == FurnaceState.PAUSED_OFFLINE && furnace.lastAdvancedAt == now) {
                return false;
            }
            furnace.state = FurnaceState.PAUSED_OFFLINE;
            furnace.lastAdvancedAt = now;
            furnace.markChanged(now);
            return true;
        }
    }

    /** 消耗给定绝对时间前尚未处理的运行区间。 */
    private void advanceActive(VirtualFurnace furnace, long now) {
        if (now < furnace.lastAdvancedAt) {
            // 墙上时钟回拨或跨线程调用乱序时保持单调基线，避免下一次重复计算时间。
            return;
        }

        long elapsed = now - furnace.lastAdvancedAt;
        furnace.lastAdvancedAt = now;
        boolean changed = false;
        int settlements = 0;

        while (elapsed > 0L) {
            Optional<ResolvedInput> resolved = resolveInputRecipe(furnace);
            if (resolved.isEmpty()) {
                changed |= resetInvalidCook(furnace);
                changed |= burnWithoutCooking(furnace, elapsed);
                elapsed = 0L;
                break;
            }
            ResolvedInput selected = resolved.get();
            FurnaceRecipeSpec recipe = selected.recipe();
            changed |= prepareVisibleInput(furnace, selected);
            if (!canAccept(furnace, recipe.result())) {
                changed |= burnWithoutCooking(furnace, elapsed);
                furnace.state = FurnaceState.BLOCKED_OUTPUT;
                elapsed = 0L;
                break;
            }
            if (!ensureBurning(furnace)) {
                furnace.state = FurnaceState.IDLE;
                elapsed = 0L;
                break;
            }

            long cookRemaining = furnace.cookDurationMillis - furnace.cookProgressMillis;
            long step = Math.min(elapsed, Math.min(furnace.burnRemainingMillis, cookRemaining));
            if (step <= 0L) {
                break;
            }
            furnace.cookProgressMillis += step;
            furnace.burnRemainingMillis -= step;
            elapsed -= step;
            changed = true;

            if (furnace.cookProgressMillis >= furnace.cookDurationMillis) {
                settleVisibleInput(furnace);
                settlements++;
            }

            if (settlements >= maxSettlementsPerAdvance && elapsed > 0L) {
                furnace.lastAdvancedAt = now - elapsed;
                break;
            }
        }

        Optional<ResolvedInput> next = resolveInputRecipe(furnace);
        if (next.isPresent()) {
            changed |= prepareVisibleInput(furnace, next.get());
        } else {
            changed |= resetInvalidCook(furnace);
            if (settlements > 0 && furnace.completedBatchCycle < furnace.cycle) {
                furnace.completedBatchCycle = furnace.cycle;
                changed = true;
            }
        }

        FurnaceState calculated = calculateState(furnace);
        if (furnace.state != calculated) {
            furnace.state = calculated;
            changed = true;
        }
        if (changed) {
            furnace.markChanged(now);
        }
    }

    /** 根据当前可见输入槽查找熔炉配方。 */
    private Optional<ResolvedInput> resolveInputRecipe(VirtualFurnace furnace) {
        int activeSlots = furnace.upgrades.inputSlotLevel();
        if (furnace.recipeKey != null && furnace.processingInputSlot < activeSlots) {
            ItemStack selected = furnace.inputAt(furnace.processingInputSlot);
            Optional<FurnaceRecipeSpec> pinned = FurnaceItems.isEmpty(selected)
                    ? Optional.empty()
                    : recipes.resolve(furnace.type, selected);
            if (pinned.isPresent() && pinned.get().key().equals(furnace.recipeKey)) {
                return Optional.of(new ResolvedInput(furnace.processingInputSlot, pinned.get()));
            }
        }
        for (int slot = 0; slot < activeSlots; slot++) {
            ItemStack input = furnace.inputAt(slot);
            if (FurnaceItems.isEmpty(input)) {
                continue;
            }
            Optional<FurnaceRecipeSpec> recipe = recipes.resolve(furnace.type, input);
            if (recipe.isPresent()) {
                return Optional.of(new ResolvedInput(slot, recipe.get()));
            }
        }
        return Optional.empty();
    }

    /** 为当前可见原料准备稳定配方元数据，但不会提前扣除原料。 */
    private boolean prepareVisibleInput(VirtualFurnace furnace, ResolvedInput selected) {
        FurnaceRecipeSpec recipe = selected.recipe();
        if (recipe.key().equals(furnace.recipeKey)
                && furnace.processingInputSlot == selected.slotIndex()
                && furnace.cookDurationMillis > 0L
                && !FurnaceItems.isEmpty(furnace.processingResult)
                && furnace.processingResult.isSimilar(recipe.result())
                && Double.compare(furnace.processingExperiencePerItem, recipe.experiencePerItem()) == 0) {
            return false;
        }
        furnace.processingResult = recipe.result();
        furnace.processingInputSlot = selected.slotIndex();
        furnace.recipeKey = recipe.key();
        furnace.cookProgressMillis = 0L;
        double speed = upgradeEffects.smeltingSpeedMultiplier(furnace.upgrades.smeltingSpeedLevel());
        furnace.cookDurationMillis = scaledDuration(recipe.cookDurationMillis(), 1.0D / speed);
        furnace.processingExperiencePerItem = recipe.experiencePerItem();
        return true;
    }

    /** 在没有有效输入时清除加工进度。 */
    private boolean resetInvalidCook(VirtualFurnace furnace) {
        if (furnace.recipeKey == null && furnace.cookProgressMillis == 0L && furnace.cookDurationMillis == 0L) {
            return false;
        }
        furnace.resetCook();
        return true;
    }

    /** 燃料已经点燃但当前无法加工时，仍按真实经过时间减少剩余燃烧时间。 */
    private boolean burnWithoutCooking(VirtualFurnace furnace, long elapsed) {
        long burned = Math.min(elapsed, furnace.burnRemainingMillis);
        furnace.burnRemainingMillis -= burned;
        return burned > 0L;
    }

    /** 确保存在可用燃烧时间；需要时从燃料槽点燃一个燃料物品。 */
    private boolean ensureBurning(VirtualFurnace furnace) {
        if (furnace.burnRemainingMillis > 0L) {
            return true;
        }
        for (int slot = 0; slot < furnace.upgrades.fuelSlotLevel(); slot++) {
            Optional<FuelSpec> fuel = fuels.resolve(furnace.fuelAt(slot));
            if (fuel.isPresent()) {
                consumeFuel(furnace, slot, fuel.get());
                return true;
            }
        }
        return false;
    }

    /** 消耗一个燃料物品并记录本轮燃烧时长及容器返还物。 */
    private void consumeFuel(VirtualFurnace furnace, int slotIndex, FuelSpec fuelSpec) {
        ItemStack remainder = fuelSpec.remainder();
        ItemStack remainingFuel = FurnaceItems.subtract(furnace.fuelAt(slotIndex), 1);
        ItemStack nextFuel = FurnaceItems.isEmpty(remainingFuel) && !FurnaceItems.isEmpty(remainder)
                ? remainder
                : remainingFuel;
        furnace.setFuel(slotIndex, nextFuel);
        double multiplier = upgradeEffects.fuelDurationMultiplier(furnace.upgrades.fuelEfficiencyLevel());
        long duration = scaledDuration(fuelSpec.burnDurationMillis(), multiplier);
        furnace.burnRemainingMillis = duration;
        furnace.currentFuelDurationMillis = duration;
    }

    /** 在本轮完成时原子扣除一个可见原料并结算产物与经验。 */
    private void settleVisibleInput(VirtualFurnace furnace) {
        long targetCycle = furnace.cycle + 1L;
        if (furnace.settledCycle >= targetCycle) {
            furnace.resetCook();
            return;
        }

        furnace.setInput(
                furnace.processingInputSlot,
                FurnaceItems.subtract(furnace.inputAt(furnace.processingInputSlot), 1)
        );
        addResult(furnace);
        furnace.cycle = targetCycle;
        furnace.settledCycle = targetCycle;
        furnace.resetCook();
    }

    /** 把当前稳定配方产物和经验追加到结果槽。 */
    private void addResult(VirtualFurnace furnace) {
        ItemStack result = furnace.processingResult.clone();
        int outputSlot = acceptingOutputSlot(furnace, result);
        ItemStack current = furnace.outputAt(outputSlot);
        if (FurnaceItems.isEmpty(current)) {
            furnace.setOutput(outputSlot, result);
        } else {
            current.setAmount(current.getAmount() + result.getAmount());
            furnace.setOutput(outputSlot, current);
        }
        furnace.setOutputExperience(
                outputSlot,
                furnace.outputExperienceAt(outputSlot)
                        + furnace.processingExperiencePerItem * result.getAmount()
        );
    }

    /** 根据资源、燃烧和输出空间计算对外状态。 */
    private FurnaceState calculateState(VirtualFurnace furnace) {
        Optional<ResolvedInput> recipe = resolveInputRecipe(furnace);
        if (recipe.isPresent() && !canAccept(furnace, recipe.get().recipe().result())) {
            return FurnaceState.BLOCKED_OUTPUT;
        }
        if (furnace.burnRemainingMillis > 0L) {
            return FurnaceState.RUNNING;
        }
        return FurnaceState.IDLE;
    }

    /** 判断结果槽是否能完整接收一次配方产物。 */
    private boolean canAccept(VirtualFurnace furnace, ItemStack result) {
        return acceptingOutputSlot(furnace, result) >= 0;
    }

    /** 返回能完整接收一次配方产物的已解锁输出槽，找不到时返回负一。 */
    private int acceptingOutputSlot(VirtualFurnace furnace, ItemStack result) {
        int emptySlot = -1;
        for (int slot = 0; slot < furnace.upgrades.outputSlotLevel(); slot++) {
            ItemStack current = furnace.outputAt(slot);
            if (FurnaceItems.isEmpty(current)) {
                if (emptySlot < 0) {
                    emptySlot = slot;
                }
                continue;
            }
            if (current.isSimilar(result)
                    && current.getAmount() + result.getAmount() <= current.getMaxStackSize()) {
                return slot;
            }
        }
        return result.getAmount() <= result.getMaxStackSize() ? emptySlot : -1;
    }

    /** 按倍率缩放时长并对溢出饱和，结果至少为一毫秒。 */
    private long scaledDuration(long baseDuration, double multiplier) {
        double scaled = baseDuration * multiplier;
        if (!Double.isFinite(scaled) || scaled >= Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return Math.max(1L, Math.round(scaled));
    }

    /** 保存本轮选中的逻辑原料槽和对应稳定配方。 */
    private record ResolvedInput(int slotIndex, FurnaceRecipeSpec recipe) {
    }
}
