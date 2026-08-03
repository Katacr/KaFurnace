package org.katacr.kafurnace.render;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.furnace.FuelSpec;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;

/** 将熔炉快照转换为可直接用于 UI 名称和 Lore 的稳定内置变量。 */
public final class FurnaceUiVariables {
    private static final int PROGRESS_BAR_LENGTH = 20;
    private static final String COOK_PROGRESS_COLOR = "&b";
    private static final String BURN_REMAINING_COLOR = "&6";
    private static final String EMPTY_PROGRESS_COLOR = "&8";
    private static final FurnaceFuelRegistry EMPTY_FUEL_REGISTRY = fuel -> Optional.empty();
    private static final DateTimeFormatter FINISH_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private FurnaceUiVariables() {
    }

    /** 创建等级、状态、物品数量以及熔炼和燃烧时间变量。 */
    public static Map<String, String> from(FurnaceSnapshot snapshot, String stateName, long now) {
        return from(snapshot, stateName, now, EMPTY_FUEL_REGISTRY);
    }

    /** 使用实际燃料规则创建包含全部燃料时长与充足性判断的完整 UI 变量。 */
    public static Map<String, String> from(
            FurnaceSnapshot snapshot,
            String stateName,
            long now,
            FurnaceFuelRegistry fuels
    ) {
        return from(snapshot, stateName, now, fuels, FurnaceUpgradeEffects.NONE);
    }

    /** 使用实际燃料规则和升级倍率创建完整多槽 UI 变量。 */
    public static Map<String, String> from(
            FurnaceSnapshot snapshot,
            String stateName,
            long now,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        Objects.requireNonNull(fuels, "fuels");
        Objects.requireNonNull(upgradeEffects, "upgradeEffects");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("fuel_efficiency_level", Integer.toString(snapshot.upgrades().fuelEfficiencyLevel()));
        values.put("smelting_speed_level", Integer.toString(snapshot.upgrades().smeltingSpeedLevel()));
        values.put("input_slot_level", Integer.toString(snapshot.upgrades().inputSlotLevel()));
        values.put("fuel_slot_level", Integer.toString(snapshot.upgrades().fuelSlotLevel()));
        values.put("output_slot_level", Integer.toString(snapshot.upgrades().outputSlotLevel()));
        String offlineSmelting = Boolean.toString(snapshot.upgrades().offlineSmeltingEnabled());
        values.put("offline_smelting", offlineSmelting);
        values.put("offline_smelting_enabled", offlineSmelting);
        String autoDelivery = Boolean.toString(snapshot.upgrades().autoOutputDeliveryEnabled());
        values.put("auto_output_delivery", autoDelivery);
        values.put("auto_output_delivery_enabled", autoDelivery);
        String completionNotification = Boolean.toString(snapshot.upgrades().completionNotificationEnabled());
        values.put("completion_notification", completionNotification);
        values.put("completion_notification_enabled", completionNotification);
        values.put("furnace_index", Integer.toString(snapshot.furnaceIndex()));
        values.put("furnace_type", snapshot.type().name());
        values.put("state", stateName);
        values.put("state_id", snapshot.state().name());
        values.put("completed", Long.toString(snapshot.cycle()));
        List<ItemStack> inputs = snapshot.inputs().subList(0, snapshot.upgrades().inputSlotLevel());
        List<ItemStack> fuelItems = snapshot.fuels().subList(0, snapshot.upgrades().fuelSlotLevel());
        List<ItemStack> outputs = snapshot.outputs().subList(0, snapshot.upgrades().outputSlotLevel());
        putItems(values, "input", inputs);
        putItems(values, "fuel", fuelItems);
        putItems(values, "output", outputs);

        long cookElapsed = snapshot.cookElapsedMillis();
        long cookTotal = snapshot.cookTotalMillis();
        long cookRemaining = snapshot.cookRemainingMillis();
        putDuration(values, "cook_elapsed", cookElapsed);
        putDuration(values, "cook_total", cookTotal);
        putRemainingDuration(values, "cook_remaining", cookRemaining);
        values.put("smelt_progress_seconds", seconds(cookElapsed));
        values.put("smelt_total_seconds", seconds(cookTotal));
        values.put("smelt_remaining_seconds", remainingSeconds(cookRemaining));
        values.put("cook_progress_seconds", seconds(cookElapsed));
        String cookPercent = percent(snapshot.cookProgress());
        values.put("cook_progress", cookPercent);
        values.put("cook_percent", cookPercent);
        values.put("cook_progress_bar", progressBar(snapshot.cookProgress(), COOK_PROGRESS_COLOR));

        long burnElapsed = snapshot.burnElapsedMillis();
        long burnTotal = snapshot.burnTotalMillis();
        long burnRemaining = snapshot.burnRemainingMillis();
        putDuration(values, "burn_elapsed", burnElapsed);
        putDuration(values, "burn_total", burnTotal);
        putRemainingDuration(values, "burn_remaining", burnRemaining);
        values.put("fuel_elapsed_seconds", seconds(burnElapsed));
        values.put("fuel_total_seconds", seconds(burnTotal));
        values.put("fuel_remaining_seconds", remainingSeconds(burnRemaining));
        values.put("fuel_time_seconds", seconds(burnTotal));
        values.put("burn_progress_seconds", seconds(burnElapsed));
        values.put("burn_progress", percent(1.0D - snapshot.burnProgress()));
        String burnRemainingPercent = percent(snapshot.burnProgress());
        values.put("burn_remaining_percent", burnRemainingPercent);
        values.put("burn_percent", burnRemainingPercent);
        values.put("burn_progress_bar", progressBar(snapshot.burnProgress(), BURN_REMAINING_COLOR));

        int inputAmount = totalAmount(inputs);
        long cookAllTotal = saturatedMultiply(cookTotal, inputAmount);
        long queuedAfterCurrent = saturatedMultiply(cookTotal, Math.max(0, inputAmount - 1));
        long cookAllRemaining = cookTotal <= 0L || inputAmount <= 0
                ? 0L
                : saturatedAdd(cookRemaining, queuedAfterCurrent);
        putDuration(values, "cook_all_total", cookAllTotal);
        putRemainingDuration(values, "cook_all_remaining", cookAllRemaining);
        values.put("estimated_all_seconds", remainingSeconds(cookAllRemaining));
        values.put("estimated_remaining_seconds", remainingSeconds(cookAllRemaining));
        boolean estimateAvailable = inputAmount > 0 && cookTotal > 0L;

        double fuelMultiplier = upgradeEffects.fuelDurationMultiplier(
                snapshot.upgrades().fuelEfficiencyLevel()
        );
        long storedFuelDuration = storedFuelDuration(fuelItems, fuels, fuelMultiplier);
        long fuelAllRemaining = saturatedAdd(burnRemaining, storedFuelDuration);
        putRemainingDuration(values, "fuel_all_remaining", fuelAllRemaining);
        values.put(
                "fuel_sufficient_for_all_input",
                Boolean.toString(estimateAvailable && fuelAllRemaining >= cookAllRemaining)
        );

        long finishAt = estimateAvailable ? saturatedAdd(Math.max(0L, now), cookAllRemaining) : 0L;
        values.put("cook_all_finish_epoch_ms", Long.toString(finishAt));
        values.put("cook_all_finish_time", estimateAvailable
                ? FINISH_TIME_FORMAT.format(Instant.ofEpochMilli(finishAt).atZone(ZoneId.systemDefault()))
                : "-");
        values.put("percent", "0");
        return values;
    }

    /** 写入多槽中第一个物品类型和所有已解锁槽位的合计数量。 */
    private static void putItems(Map<String, String> values, String prefix, List<ItemStack> items) {
        ItemStack first = items.stream().filter(item -> amount(item) > 0).findFirst().orElse(null);
        values.put(prefix + "_type", first == null ? Material.AIR.name() : first.getType().name());
        values.put(prefix + "_amount", Integer.toString(totalAmount(items)));
    }

    /** 返回一个虚拟槽位中的有效物品数量。 */
    private static int amount(ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0 ? 0 : item.getAmount();
    }

    /** 按燃料槽当前材质和数量计算尚未点燃部分可提供的总燃烧毫秒数。 */
    private static long storedFuelDuration(
            List<ItemStack> fuelItems,
            FurnaceFuelRegistry fuels,
            double multiplier
    ) {
        long total = 0L;
        for (ItemStack fuel : fuelItems) {
            int fuelAmount = amount(fuel);
            FuelSpec spec = fuelAmount <= 0 ? null : fuels.resolve(fuel).orElse(null);
            if (spec == null) {
                continue;
            }
            long perItem = scaledDuration(spec.burnDurationMillis(), multiplier);
            total = saturatedAdd(total, saturatedMultiply(perItem, fuelAmount));
        }
        return total;
    }

    /** 返回多个槽位中的合计物品数量。 */
    private static int totalAmount(List<ItemStack> items) {
        long total = items.stream().mapToLong(FurnaceUiVariables::amount).sum();
        return total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    /** 按升级倍率缩放燃料时长并对溢出饱和。 */
    private static long scaledDuration(long duration, double multiplier) {
        double scaled = duration * multiplier;
        if (!Double.isFinite(scaled) || scaled >= Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return Math.max(1L, Math.round(scaled));
    }

    /** 同时写入指定时长的精确毫秒值和十进制秒数值。 */
    private static void putDuration(Map<String, String> values, String prefix, long millis) {
        long safeMillis = Math.max(0L, millis);
        values.put(prefix + "_ms", Long.toString(safeMillis));
        values.put(prefix + "_seconds", seconds(safeMillis));
    }

    /** 写入精确剩余毫秒，并把剩余秒向上取整为适合倒计时显示的整数。 */
    private static void putRemainingDuration(Map<String, String> values, String prefix, long millis) {
        long safeMillis = Math.max(0L, millis);
        values.put(prefix + "_ms", Long.toString(safeMillis));
        values.put(prefix + "_seconds", remainingSeconds(safeMillis));
    }

    /** 把毫秒转换为不带无意义末尾零的十进制秒数。 */
    private static String seconds(long millis) {
        return BigDecimal.valueOf(millis, 3).stripTrailingZeros().toPlainString();
    }

    /** 把剩余毫秒向上取整为非负整数秒，避免未完成时提前显示零秒。 */
    private static String remainingSeconds(long millis) {
        long safeMillis = Math.max(0L, millis);
        long roundedUp = safeMillis == 0L ? 0L : 1L + (safeMillis - 1L) / 1_000L;
        return Long.toString(roundedUp);
    }

    /** 把零到一的比例转换为不带小数的百分比。 */
    private static String percent(double progress) {
        return String.format(Locale.ROOT, "%.0f", Math.max(0.0D, Math.min(1.0D, progress)) * 100.0D);
    }

    /** 构建固定 20 段的彩色进度条，填充段使用指定颜色，未填充段使用深灰色。 */
    private static String progressBar(double progress, String filledColor) {
        double clamped = Math.max(0.0D, Math.min(1.0D, progress));
        int filled = (int) Math.floor(clamped * PROGRESS_BAR_LENGTH);
        return filledColor
                + "|".repeat(filled)
                + EMPTY_PROGRESS_COLOR
                + "|".repeat(PROGRESS_BAR_LENGTH - filled);
    }

    /** 执行溢出时饱和到 Long.MAX_VALUE 的非负乘法。 */
    private static long saturatedMultiply(long value, int multiplier) {
        if (value <= 0L || multiplier <= 0) {
            return 0L;
        }
        return value > Long.MAX_VALUE / multiplier ? Long.MAX_VALUE : value * multiplier;
    }

    /** 执行溢出时饱和到 Long.MAX_VALUE 的非负加法。 */
    private static long saturatedAdd(long first, long second) {
        if (first >= Long.MAX_VALUE - second) {
            return Long.MAX_VALUE;
        }
        return first + second;
    }
}
