package org.katacr.kafurnace.render;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.bukkit.configuration.ConfigurationSection;
import org.katacr.kafurnace.i18n.MessageService;

/** 将原始 UI/PAPI 变量转换为本地化布尔值、经济名称和可配置时间文本。 */
public final class UiVariableFormatter {
    private static final String DEFAULT_TIME_FORMAT = "yyyy-MM-dd HH:mm:ss";
    private static final String DEFAULT_COUNTDOWN_DAY_UNIT = "d";
    private static final String DEFAULT_COUNTDOWN_HOUR_UNIT = "h";
    private static final String DEFAULT_COUNTDOWN_MINUTE_UNIT = "m";
    private static final String DEFAULT_COUNTDOWN_SECOND_UNIT = "s";
    private static final UiVariableFormatter DEFAULT_FORMATTER = new UiVariableFormatter(
            Function.identity(),
            DEFAULT_TIME_FORMAT,
            DEFAULT_COUNTDOWN_DAY_UNIT,
            DEFAULT_COUNTDOWN_HOUR_UNIT,
            DEFAULT_COUNTDOWN_MINUTE_UNIT,
            DEFAULT_COUNTDOWN_SECOND_UNIT
    );
    private static final Map<String, Boolean> DURATION_FIELDS = Map.ofEntries(
            Map.entry("cook_elapsed", false),
            Map.entry("cook_total", false),
            Map.entry("cook_remaining", true),
            Map.entry("burn_elapsed", false),
            Map.entry("burn_total", false),
            Map.entry("burn_remaining", true),
            Map.entry("cook_all_total", false),
            Map.entry("cook_all_remaining", true),
            Map.entry("fuel_all_remaining", true)
    );

    private final Function<String, String> translations;
    private final DateTimeFormatter absoluteTimeFormatter;
    private final CountdownUnits countdownUnits;

    /** 使用当前语言服务和主配置创建显示变量格式化器。 */
    public static UiVariableFormatter from(MessageService messages, ConfigurationSection config) {
        Objects.requireNonNull(messages, "messages");
        Objects.requireNonNull(config, "config");
        return new UiVariableFormatter(
                messages::get,
                requiredText(config, "time_format"),
                requiredText(config, "countdown_format.day"),
                requiredText(config, "countdown_format.hour"),
                requiredText(config, "countdown_format.minute"),
                requiredText(config, "countdown_format.second")
        );
    }

    /** 返回保留旧英文标识并使用稳定默认时间格式的轻量格式化器。 */
    public static UiVariableFormatter defaults() {
        return DEFAULT_FORMATTER;
    }

    /** 创建使用指定翻译函数、绝对时间格式和四个倒计时单位文本的格式化器。 */
    public UiVariableFormatter(
            Function<String, String> translations,
            String timeFormat,
            String dayUnit,
            String hourUnit,
            String minuteUnit,
            String secondUnit
    ) {
        this.translations = Objects.requireNonNull(translations, "translations");
        try {
            this.absoluteTimeFormatter = DateTimeFormatter.ofPattern(timeFormat);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("time_format 包含无效日期时间格式: " + timeFormat, exception);
        }
        this.countdownUnits = CountdownUnits.create(dayUnit, hourUnit, minuteUnit, secondUnit);
    }

    /** 本地化完整变量表，并为转换过的标量保留同名 _raw 原始变量。 */
    public Map<String, String> format(Map<String, String> rawValues) {
        Objects.requireNonNull(rawValues, "rawValues");
        Map<String, String> values = new LinkedHashMap<>(rawValues);
        for (Map.Entry<String, String> entry : rawValues.entrySet()) {
            String key = entry.getKey();
            String raw = entry.getValue();
            String formatted = formatScalar(raw);
            if (!key.endsWith("_raw") && isLocalizableScalar(raw)) {
                values.put(key + "_raw", raw);
                values.put(key, formatted);
            }
        }

        for (Map.Entry<String, Boolean> entry : DURATION_FIELDS.entrySet()) {
            putDuration(values, rawValues, entry.getKey(), entry.getValue());
        }
        alias(values, "smelt_progress_time", "cook_elapsed_time");
        alias(values, "smelt_total_time", "cook_total_time");
        alias(values, "smelt_remaining_time", "cook_remaining_time");
        alias(values, "cook_progress_time", "cook_elapsed_time");
        alias(values, "fuel_elapsed_time", "burn_elapsed_time");
        alias(values, "fuel_total_time", "burn_total_time");
        alias(values, "fuel_remaining_time", "burn_remaining_time");
        alias(values, "fuel_time", "burn_total_time");
        alias(values, "burn_progress_time", "burn_elapsed_time");
        alias(values, "estimated_all_time", "cook_all_remaining_time");
        alias(values, "estimated_remaining_time", "cook_all_remaining_time");

        long finishEpoch = parseLong(rawValues.get("cook_all_finish_epoch_ms"));
        if (finishEpoch > 0L) {
            values.put(
                    "cook_all_finish_time",
                    absoluteTimeFormatter.format(Instant.ofEpochMilli(finishEpoch).atZone(ZoneId.systemDefault()))
            );
        }
        return values;
    }

    /** 本地化一个布尔值或经济提供方标识，其他文本保持不变。 */
    public String formatScalar(String rawValue) {
        if (rawValue == null) {
            return "";
        }
        return switch (rawValue.toLowerCase(Locale.ROOT)) {
            case "true" -> translate("variables.boolean.true", rawValue);
            case "false" -> translate("variables.boolean.false", rawValue);
            case "vault" -> translate("variables.provider.vault", rawValue);
            case "playerpoints" -> translate("variables.provider.playerpoints", rawValue);
            default -> rawValue;
        };
    }

    /** 判断原始文本是否属于会生成 _raw 配对变量的本地化标量。 */
    private static boolean isLocalizableScalar(String rawValue) {
        if (rawValue == null) {
            return false;
        }
        return switch (rawValue.toLowerCase(Locale.ROOT)) {
            case "true", "false", "vault", "playerpoints" -> true;
            default -> false;
        };
    }

    /** 使用 countdown_format 把毫秒值转换为时长文本。 */
    public String formatCountdown(long millis, boolean roundUp) {
        return countdownUnits.format(Math.max(0L, millis), roundUp);
    }

    /** 使用 time_format 把时间戳转换为服务器时区中的绝对时间文本。 */
    public String formatAbsoluteTime(long epochMillis) {
        return absoluteTimeFormatter.format(
                Instant.ofEpochMilli(Math.max(0L, epochMillis)).atZone(ZoneId.systemDefault())
        );
    }

    /** 读取必需的非空文本，并在配置错误中保留完整键名。 */
    private static String requiredText(ConfigurationSection config, String path) {
        String value = config.getString(path);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缺少或为空的配置键: " + path);
        }
        return value;
    }

    /** 写入一个以 _ms 原始变量为来源的可读 _time 时长变量。 */
    private void putDuration(
            Map<String, String> target,
            Map<String, String> source,
            String prefix,
            boolean roundUp
    ) {
        String rawMillis = source.get(prefix + "_ms");
        if (rawMillis != null) {
            target.put(prefix + "_time", formatCountdown(parseLong(rawMillis), roundUp));
        }
    }

    /** 复制已经生成的格式化时间变量作为兼容别名。 */
    private static void alias(Map<String, String> values, String alias, String source) {
        String value = values.get(source);
        if (value != null) {
            values.put(alias, value);
        }
    }

    /** 安全读取内部非负时间值；异常输入回退为零。 */
    private static long parseLong(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(value));
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    /** 读取语言键；轻量测试环境没有加载语言时保留原始英文标识。 */
    private String translate(String key, String fallback) {
        String translated = translations.apply(key);
        return translated == null || translated.equals(key) ? fallback : translated;
    }

    /** 保存四个字面量时长单位，并负责省略数值为零的区间。 */
    private static final class CountdownUnits {
        private final String dayUnit;
        private final String hourUnit;
        private final String minuteUnit;
        private final String secondUnit;

        /** 保存经过非空校验的四个不可变单位文本。 */
        private CountdownUnits(
                String dayUnit,
                String hourUnit,
                String minuteUnit,
                String secondUnit
        ) {
            this.dayUnit = dayUnit;
            this.hourUnit = hourUnit;
            this.minuteUnit = minuteUnit;
            this.secondUnit = secondUnit;
        }

        /** 校验并创建 countdown_format 下的四个字面量单位。 */
        private static CountdownUnits create(
                String dayUnit,
                String hourUnit,
                String minuteUnit,
                String secondUnit
        ) {
            return new CountdownUnits(
                    requireUnit("countdown_format.day", dayUnit),
                    requireUnit("countdown_format.hour", hourUnit),
                    requireUnit("countdown_format.minute", minuteUnit),
                    requireUnit("countdown_format.second", secondUnit)
            );
        }

        /** 输出全部非零区间；零时长固定使用秒区间格式，避免生成空文本。 */
        private String format(long millis, boolean roundUp) {
            long totalSeconds = roundUp && millis > 0L
                    ? 1L + (millis - 1L) / 1_000L
                    : millis / 1_000L;
            long dayValue = totalSeconds / 86_400L;
            long hourValue = totalSeconds / 3_600L % 24L;
            long minuteValue = totalSeconds / 60L % 60L;
            long secondValue = totalSeconds % 60L;
            StringBuilder result = new StringBuilder();
            appendNonZero(result, dayValue, dayUnit);
            appendNonZero(result, hourValue, hourUnit);
            appendNonZero(result, minuteValue, minuteUnit);
            appendNonZero(result, secondValue, secondUnit);
            return result.length() == 0 ? "0" + secondUnit : result.toString();
        }

        /** 只把非零区间加入最终倒计时文本。 */
        private static void appendNonZero(StringBuilder target, long value, String unit) {
            if (value > 0L) {
                target.append(value).append(unit);
            }
        }

        /** 读取构造参数中的必需单位文本，避免默认格式化器产生空区间。 */
        private static String requireUnit(String path, String unit) {
            if (unit == null || unit.isBlank()) {
                throw new IllegalArgumentException("缺少或为空的配置键: " + path);
            }
            return unit;
        }
    }
}
