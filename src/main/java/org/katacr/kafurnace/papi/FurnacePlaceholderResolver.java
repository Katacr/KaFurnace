package org.katacr.kafurnace.papi;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.bukkit.ChatColor;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.render.FurnaceUiVariables;

/** 把 kafurnace 占位符参数映射为指定玩家和熔炉序号的只读快照值。 */
final class FurnacePlaceholderResolver {
    private static final String EMPTY_PROGRESS_BAR = "&8" + "|".repeat(20);
    private static final Set<String> COLORIZED_FIELDS = Set.of(
            "cook_progress_bar",
            "burn_progress_bar"
    );
    private static final Set<String> SUPPORTED_FIELDS = Set.of(
            "fuel_efficiency_level",
            "smelting_speed_level",
            "input_slot_level",
            "fuel_slot_level",
            "output_slot_level",
            "offline_smelting",
            "offline_smelting_enabled",
            "auto_output_delivery",
            "auto_output_delivery_enabled",
            "completion_notification",
            "completion_notification_enabled",
            "furnace_index",
            "furnace_type",
            "state",
            "state_id",
            "completed",
            "input_type",
            "input_amount",
            "fuel_type",
            "fuel_amount",
            "output_type",
            "output_amount",
            "cook_elapsed_ms",
            "cook_elapsed_seconds",
            "cook_total_ms",
            "cook_total_seconds",
            "cook_remaining_ms",
            "cook_remaining_seconds",
            "smelt_progress_seconds",
            "smelt_total_seconds",
            "smelt_remaining_seconds",
            "cook_progress_seconds",
            "cook_progress",
            "cook_percent",
            "cook_progress_bar",
            "burn_elapsed_ms",
            "burn_elapsed_seconds",
            "burn_total_ms",
            "burn_total_seconds",
            "burn_remaining_ms",
            "burn_remaining_seconds",
            "fuel_elapsed_seconds",
            "fuel_total_seconds",
            "fuel_remaining_seconds",
            "fuel_time_seconds",
            "fuel_all_remaining_ms",
            "fuel_all_remaining_seconds",
            "fuel_sufficient_for_all_input",
            "burn_progress_seconds",
            "burn_progress",
            "burn_remaining_percent",
            "burn_percent",
            "burn_progress_bar",
            "cook_all_total_ms",
            "cook_all_total_seconds",
            "cook_all_remaining_ms",
            "cook_all_remaining_seconds",
            "estimated_all_seconds",
            "estimated_remaining_seconds",
            "cook_all_finish_epoch_ms",
            "cook_all_finish_time"
    );

    private final Function<UUID, List<FurnaceSnapshot>> snapshotLookup;
    private final FurnaceFuelRegistry fuels;
    private final FurnaceUpgradeEffects upgradeEffects;

    /** 创建从领域服务读取玩家熔炉快照的变量解析器。 */
    FurnacePlaceholderResolver(Function<UUID, List<FurnaceSnapshot>> snapshotLookup) {
        this(snapshotLookup, fuel -> Optional.empty(), FurnaceUpgradeEffects.NONE);
    }

    /** 创建同时使用实际燃料规则计算总燃烧时间的变量解析器。 */
    FurnacePlaceholderResolver(
            Function<UUID, List<FurnaceSnapshot>> snapshotLookup,
            FurnaceFuelRegistry fuels
    ) {
        this(snapshotLookup, fuels, FurnaceUpgradeEffects.NONE);
    }

    /** 创建同时使用实际燃料规则和当前升级倍率的变量解析器。 */
    FurnacePlaceholderResolver(
            Function<UUID, List<FurnaceSnapshot>> snapshotLookup,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        this.snapshotLookup = snapshotLookup;
        this.fuels = fuels;
        this.upgradeEffects = upgradeEffects;
    }

    /** 解析形如 1_cook_progress 的参数；格式或字段未知时返回 null。 */
    String resolve(UUID ownerId, String parameters, long now) {
        if (ownerId == null || parameters == null) {
            return null;
        }
        String normalized = parameters.trim().toLowerCase(Locale.ROOT);
        int separator = normalized.indexOf('_');
        if (separator <= 0 || separator == normalized.length() - 1) {
            return null;
        }

        int furnaceIndex;
        try {
            furnaceIndex = Integer.parseInt(normalized.substring(0, separator));
        } catch (NumberFormatException exception) {
            return null;
        }
        if (furnaceIndex < 1 || furnaceIndex > 10) {
            return null;
        }

        String field = normalized.substring(separator + 1);
        if (!SUPPORTED_FIELDS.contains(field)) {
            return null;
        }
        FurnaceSnapshot snapshot = snapshotLookup.apply(ownerId).stream()
                .filter(candidate -> candidate.furnaceIndex() == furnaceIndex)
                .findFirst()
                .orElse(null);
        if (snapshot == null) {
            return formatValue(field, emptyValue(furnaceIndex, field));
        }

        Map<String, String> variables = FurnaceUiVariables.from(
                snapshot,
                snapshot.state().name(),
                now,
                fuels,
                upgradeEffects
        );
        return formatValue(field, variables.get(field));
    }

    /** 把公开彩色进度条中的 & 颜色符转换为 PAPI 消费方可直接显示的颜色码。 */
    private String formatValue(String field, String value) {
        return COLORIZED_FIELDS.contains(field)
                ? ChatColor.translateAlternateColorCodes('&', value)
                : value;
    }

    /** 返回尚未购买目标序号时各类已知字段的稳定空值。 */
    private String emptyValue(int furnaceIndex, String field) {
        if (field.equals("furnace_index")) {
            return Integer.toString(furnaceIndex);
        }
        if (field.equals("furnace_type")) {
            return "FURNACE";
        }
        if (field.equals("state") || field.equals("state_id")) {
            return "IDLE";
        }
        if (field.endsWith("_type")) {
            return "AIR";
        }
        if (field.equals("cook_all_finish_time")) {
            return "-";
        }
        if (COLORIZED_FIELDS.contains(field)) {
            return EMPTY_PROGRESS_BAR;
        }
        if (field.equals("offline_smelting")
                || field.equals("offline_smelting_enabled")
                || field.equals("auto_output_delivery")
                || field.equals("auto_output_delivery_enabled")
                || field.equals("completion_notification")
                || field.equals("completion_notification_enabled")
                || field.equals("fuel_sufficient_for_all_input")) {
            return "false";
        }
        return "0";
    }
}
