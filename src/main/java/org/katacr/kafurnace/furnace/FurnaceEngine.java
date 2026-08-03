package org.katacr.kafurnace.furnace;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/** 使用墙上时钟推进燃烧、加工、输出阻塞和离线暂停状态。 */
public final class FurnaceEngine {
    private final FurnaceRecipeResolver recipes;
    private final FurnaceFuelRegistry fuels;
    private final int maxSettlementsPerAdvance;

    /** 创建使用指定配方、燃料规则和单次结算上限的熔炉引擎。 */
    public FurnaceEngine(FurnaceRecipeResolver recipes, FurnaceFuelRegistry fuels, int maxSettlementsPerAdvance) {
        this.recipes = Objects.requireNonNull(recipes, "recipes");
        this.fuels = Objects.requireNonNull(fuels, "fuels");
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
            if (!ownerOnline) {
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
            furnace.lastAdvancedAt = now;
            furnace.markChanged(now);
            return;
        }

        long elapsed = now - furnace.lastAdvancedAt;
        furnace.lastAdvancedAt = now;
        boolean changed = false;
        int settlements = 0;

        while (elapsed > 0L) {
            Optional<FurnaceRecipeSpec> resolved = resolveRecipe(furnace);
            if (resolved.isEmpty()) {
                changed |= resetInvalidCook(furnace);
                long burned = Math.min(elapsed, furnace.burnRemainingMillis);
                furnace.burnRemainingMillis -= burned;
                changed |= burned > 0L;
                elapsed = 0L;
                break;
            }

            FurnaceRecipeSpec recipe = resolved.get();
            if (!canAccept(furnace.output, recipe.result())) {
                long burned = Math.min(elapsed, furnace.burnRemainingMillis);
                furnace.burnRemainingMillis -= burned;
                changed |= burned > 0L;
                furnace.state = FurnaceState.BLOCKED_OUTPUT;
                elapsed = 0L;
                break;
            }

            if (!recipe.key().equals(furnace.recipeKey)) {
                furnace.recipeKey = recipe.key();
                furnace.cookProgressMillis = 0L;
                furnace.cookDurationMillis = recipe.cookDurationMillis();
                changed = true;
            }

            if (furnace.burnRemainingMillis <= 0L) {
                Optional<FuelSpec> fuel = fuels.resolve(furnace.fuel);
                if (fuel.isEmpty()) {
                    furnace.state = FurnaceState.IDLE;
                    elapsed = 0L;
                    break;
                }
                consumeFuel(furnace, fuel.get());
                changed = true;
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
                settle(furnace, recipe);
                settlements++;
                changed = true;
                if (settlements >= maxSettlementsPerAdvance && elapsed > 0L) {
                    furnace.lastAdvancedAt = now - elapsed;
                    break;
                }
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

    /** 根据当前原料查找仍然有效的熔炉配方。 */
    private Optional<FurnaceRecipeSpec> resolveRecipe(VirtualFurnace furnace) {
        if (FurnaceItems.isEmpty(furnace.input)) {
            return Optional.empty();
        }
        return recipes.resolve(furnace.input);
    }

    /** 在原料为空或不再匹配配方时清除加工进度。 */
    private boolean resetInvalidCook(VirtualFurnace furnace) {
        if (furnace.recipeKey == null && furnace.cookProgressMillis == 0L && furnace.cookDurationMillis == 0L) {
            return false;
        }
        furnace.resetCook();
        return true;
    }

    /** 消耗一个燃料物品并记录本轮燃烧时长及容器返还物。 */
    private void consumeFuel(VirtualFurnace furnace, FuelSpec fuelSpec) {
        ItemStack remainder = fuelSpec.remainder();
        ItemStack remainingFuel = FurnaceItems.subtract(furnace.fuel, 1);
        furnace.fuel = FurnaceItems.isEmpty(remainingFuel) && !FurnaceItems.isEmpty(remainder)
                ? remainder
                : remainingFuel;
        furnace.burnRemainingMillis = fuelSpec.burnDurationMillis();
        furnace.currentFuelDurationMillis = fuelSpec.burnDurationMillis();
    }

    /** 幂等结算一次加工周期的原料、产物和待提取经验。 */
    private void settle(VirtualFurnace furnace, FurnaceRecipeSpec recipe) {
        long targetCycle = furnace.cycle + 1L;
        if (furnace.settledCycle >= targetCycle) {
            furnace.resetCook();
            return;
        }

        furnace.input = FurnaceItems.subtract(furnace.input, 1);
        ItemStack result = recipe.result();
        if (FurnaceItems.isEmpty(furnace.output)) {
            furnace.output = result;
        } else {
            furnace.output.setAmount(furnace.output.getAmount() + result.getAmount());
        }
        furnace.outputExperience += recipe.experiencePerItem() * result.getAmount();
        furnace.cycle = targetCycle;
        furnace.settledCycle = targetCycle;
        furnace.resetCook();
    }

    /** 根据资源、燃烧和输出空间计算对外状态。 */
    private FurnaceState calculateState(VirtualFurnace furnace) {
        Optional<FurnaceRecipeSpec> recipe = resolveRecipe(furnace);
        if (recipe.isPresent() && !canAccept(furnace.output, recipe.get().result())) {
            return FurnaceState.BLOCKED_OUTPUT;
        }
        if (furnace.burnRemainingMillis > 0L) {
            return FurnaceState.RUNNING;
        }
        return FurnaceState.IDLE;
    }

    /** 判断结果槽是否能完整接收一次配方产物。 */
    private boolean canAccept(ItemStack currentOutput, ItemStack result) {
        if (FurnaceItems.isEmpty(currentOutput)) {
            return result.getAmount() <= result.getMaxStackSize();
        }
        return currentOutput.isSimilar(result)
                && currentOutput.getAmount() + result.getAmount() <= currentOutput.getMaxStackSize();
    }
}
