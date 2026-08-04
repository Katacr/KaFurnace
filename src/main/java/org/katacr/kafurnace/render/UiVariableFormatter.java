package org.katacr.kafurnace.render;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.bukkit.configuration.ConfigurationSection;
import org.katacr.kafurnace.i18n.MessageService;

/** 将原始 UI/PAPI 变量转换为本地化布尔值、经济名称和可配置时间文本。 */
public final class UiVariableFormatter {
    private static final String DEFAULT_TIME_FORMAT = "yyyy-MM-dd HH:mm:ss";
    private static final String DEFAULT_COUNTDOWN_FORMAT = "HH:mm:ss";
    private static final UiVariableFormatter DEFAULT_FORMATTER = new UiVariableFormatter(
            Function.identity(), DEFAULT_TIME_FORMAT, DEFAULT_COUNTDOWN_FORMAT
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
    private final CountdownPattern countdownPattern;

    /** 使用当前语言服务和主配置创建显示变量格式化器。 */
    public static UiVariableFormatter from(MessageService messages, ConfigurationSection config) {
        Objects.requireNonNull(messages, "messages");
        Objects.requireNonNull(config, "config");
        return new UiVariableFormatter(
                messages::get,
                requiredPattern(config, "time_format"),
                requiredPattern(config, "countdown_format")
        );
    }

    /** 返回保留旧英文标识并使用稳定默认时间格式的轻量格式化器。 */
    public static UiVariableFormatter defaults() {
        return DEFAULT_FORMATTER;
    }

    /** 创建使用指定翻译函数和时间格式的格式化器，供生产接入和测试复用。 */
    public UiVariableFormatter(
            Function<String, String> translations,
            String timeFormat,
            String countdownFormat
    ) {
        this.translations = Objects.requireNonNull(translations, "translations");
        try {
            this.absoluteTimeFormatter = DateTimeFormatter.ofPattern(timeFormat);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("time_format 包含无效日期时间格式: " + timeFormat, exception);
        }
        this.countdownPattern = CountdownPattern.parse(countdownFormat);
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
        return countdownPattern.format(Math.max(0L, millis), roundUp);
    }

    /** 使用 time_format 把时间戳转换为服务器时区中的绝对时间文本。 */
    public String formatAbsoluteTime(long epochMillis) {
        return absoluteTimeFormatter.format(
                Instant.ofEpochMilli(Math.max(0L, epochMillis)).atZone(ZoneId.systemDefault())
        );
    }

    /** 读取必需的非空格式字符串，并在配置错误中保留完整键名。 */
    private static String requiredPattern(ConfigurationSection config, String path) {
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

    /** 保存经过预解析的倒计时文字和 d/H/m/s 数值段。 */
    private static final class CountdownPattern {
        private final List<Part> parts;
        private final boolean containsDays;

        /** 保存不可变格式段，并记住小时是否应在天数内取余。 */
        private CountdownPattern(List<Part> parts, boolean containsDays) {
            this.parts = List.copyOf(parts);
            this.containsDays = containsDays;
        }

        /** 解析支持单引号文字转义的 d/H/m/s 倒计时格式。 */
        private static CountdownPattern parse(String pattern) {
            if (pattern == null || pattern.isBlank()) {
                throw new IllegalArgumentException("countdown_format 不能为空");
            }
            List<Part> parts = new ArrayList<>();
            StringBuilder literal = new StringBuilder();
            boolean quoted = false;
            boolean hasToken = false;
            boolean containsDays = false;
            for (int index = 0; index < pattern.length(); index++) {
                char current = pattern.charAt(index);
                if (current == '\'') {
                    if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '\'') {
                        literal.append('\'');
                        index++;
                    } else {
                        quoted = !quoted;
                    }
                    continue;
                }
                if (!quoted && isToken(current)) {
                    flushLiteral(parts, literal);
                    int width = 1;
                    while (index + 1 < pattern.length() && pattern.charAt(index + 1) == current) {
                        width++;
                        index++;
                    }
                    parts.add(Part.token(current, width));
                    hasToken = true;
                    containsDays |= current == 'd';
                } else {
                    literal.append(current);
                }
            }
            if (quoted) {
                throw new IllegalArgumentException("countdown_format 包含未闭合的单引号: " + pattern);
            }
            flushLiteral(parts, literal);
            if (!hasToken) {
                throw new IllegalArgumentException("countdown_format 至少需要 d、H、m、s 中的一种: " + pattern);
            }
            return new CountdownPattern(parts, containsDays);
        }

        /** 按预解析格式输出非负倒计时；剩余时间可向上取整到整秒。 */
        private String format(long millis, boolean roundUp) {
            long totalSeconds = roundUp && millis > 0L
                    ? 1L + (millis - 1L) / 1_000L
                    : millis / 1_000L;
            long days = totalSeconds / 86_400L;
            long hours = containsDays ? totalSeconds / 3_600L % 24L : totalSeconds / 3_600L;
            long minutes = totalSeconds / 60L % 60L;
            long seconds = totalSeconds % 60L;
            StringBuilder result = new StringBuilder();
            for (Part part : parts) {
                if (part.literal() != null) {
                    result.append(part.literal());
                    continue;
                }
                long value = switch (part.token()) {
                    case 'd' -> days;
                    case 'H' -> hours;
                    case 'm' -> minutes;
                    case 's' -> seconds;
                    default -> 0L;
                };
                appendPadded(result, value, part.width());
            }
            return result.toString();
        }

        /** 判断字符是否为受支持的时长数值标记。 */
        private static boolean isToken(char value) {
            return value == 'd' || value == 'H' || value == 'm' || value == 's';
        }

        /** 把暂存的普通文字加入格式段列表。 */
        private static void flushLiteral(List<Part> parts, StringBuilder literal) {
            if (literal.length() > 0) {
                parts.add(Part.literal(literal.toString()));
                literal.setLength(0);
            }
        }

        /** 按标记宽度补零，但不截断超过宽度的大数值。 */
        private static void appendPadded(StringBuilder target, long value, int width) {
            String text = Long.toString(value);
            target.append("0".repeat(Math.max(0, width - text.length()))).append(text);
        }
    }

    /** 表示一个倒计时普通文字段或数值标记段。 */
    private record Part(String literal, char token, int width) {
        /** 创建普通文字段。 */
        private static Part literal(String value) {
            return new Part(value, '\0', 0);
        }

        /** 创建指定宽度的数值标记段。 */
        private static Part token(char value, int width) {
            return new Part(null, value, width);
        }
    }
}
