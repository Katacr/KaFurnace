package org.katacr.kafurnace.render;

import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

/** 按固定顺序解析 UI 内置变量、可选玩家占位符和传统颜色代码。 */
public final class UiTextResolver {
    private final BiFunction<Player, String, String> playerPlaceholders;

    /** 创建只处理内置变量和颜色代码的解析器。 */
    public static UiTextResolver withoutPlayerPlaceholders() {
        return new UiTextResolver(null);
    }

    /** 创建额外调用外部玩家占位符函数的解析器。 */
    public static UiTextResolver withPlayerPlaceholders(
            BiFunction<Player, String, String> playerPlaceholders
    ) {
        return new UiTextResolver(Objects.requireNonNull(playerPlaceholders, "playerPlaceholders"));
    }

    /** 保存可选的外部占位符解析函数。 */
    private UiTextResolver(BiFunction<Player, String, String> playerPlaceholders) {
        this.playerPlaceholders = playerPlaceholders;
    }

    /** 依次替换花括号变量、玩家占位符和 & 颜色代码。 */
    public String resolve(Player player, String template, Map<String, String> replacements) {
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
        return ChatColor.translateAlternateColorCodes('&', value);
    }
}
