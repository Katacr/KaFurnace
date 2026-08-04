package org.katacr.kafurnace.render;

import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.katacr.kafurnace.integration.ExternalTextAdapter;

/** 按固定顺序解析 UI 内置变量、可选玩家占位符和传统颜色代码。 */
public final class UiTextResolver {
    private final BiFunction<Player, String, String> playerPlaceholders;
    private final BiFunction<Player, String, String> externalText;

    /** 创建只处理内置变量和颜色代码的解析器。 */
    public static UiTextResolver withoutPlayerPlaceholders() {
        return new UiTextResolver(null, ExternalTextAdapter::replace);
    }

    /** 创建额外调用外部玩家占位符函数的解析器。 */
    public static UiTextResolver withPlayerPlaceholders(
            BiFunction<Player, String, String> playerPlaceholders
    ) {
        return new UiTextResolver(
                Objects.requireNonNull(playerPlaceholders, "playerPlaceholders"),
                ExternalTextAdapter::replace
        );
    }

    /** 创建可注入占位符和字形转换器的解析器，供稳定顺序测试使用。 */
    static UiTextResolver withResolvers(
            BiFunction<Player, String, String> playerPlaceholders,
            BiFunction<Player, String, String> externalText
    ) {
        return new UiTextResolver(playerPlaceholders, Objects.requireNonNull(externalText, "externalText"));
    }

    /** 保存可选玩家占位符函数和必需的外部字形转换函数。 */
    private UiTextResolver(
            BiFunction<Player, String, String> playerPlaceholders,
            BiFunction<Player, String, String> externalText
    ) {
        this.playerPlaceholders = playerPlaceholders;
        this.externalText = externalText;
    }

    /** 替换内置变量和玩家 PAPI 占位符，但不向命令文本写入颜色或字形。 */
    public String resolvePlaceholders(Player player, String template, Map<String, String> replacements) {
        String value = Objects.requireNonNull(template, "template");
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            value = value.replace("{" + replacement.getKey() + "}", replacement.getValue());
        }
        if (player != null && playerPlaceholders != null) {
            String resolved = playerPlaceholders.apply(player, value);
            if (resolved != null) {
                value = resolved;
            }
        }
        return value;
    }

    /** 依次替换内置变量、玩家占位符、外部字形和 & 颜色代码。 */
    public String resolve(Player player, String template, Map<String, String> replacements) {
        String value = resolvePlaceholders(player, template, replacements);
        String external = externalText.apply(player, value);
        if (external != null) {
            value = external;
        }
        return ChatColor.translateAlternateColorCodes('&', value);
    }
}
