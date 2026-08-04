package org.katacr.kafurnace.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;

/** 保存普通 UI 按钮左右键可执行的受限动作列表。 */
public record UiButtonActions(List<String> leftClick, List<String> rightClick) {
    public static final UiButtonActions EMPTY = new UiButtonActions(List.of(), List.of());
    private static final Set<String> SUPPORTED_KEYS = Set.of("left-click", "right-click");

    /** 复制左右键动作，保持布局定义不可变。 */
    public UiButtonActions {
        leftClick = List.copyOf(Objects.requireNonNull(leftClick, "leftClick"));
        rightClick = List.copyOf(Objects.requireNonNull(rightClick, "rightClick"));
    }

    /** 从 button.<字符>.actions 读取并严格校验左右键动作。 */
    public static UiButtonActions read(ConfigurationSection button, String path) {
        Objects.requireNonNull(button, "button");
        if (!button.contains("actions")) {
            return EMPTY;
        }
        ConfigurationSection root = button.getConfigurationSection("actions");
        if (root == null) {
            throw new IllegalArgumentException(path + ".actions 必须为配置节");
        }
        for (String key : root.getKeys(false)) {
            if (!SUPPORTED_KEYS.contains(key)) {
                throw new IllegalArgumentException(path + ".actions 包含未知点击类型: " + key);
            }
        }
        return new UiButtonActions(
                readActions(root, "left-click", path),
                readActions(root, "right-click", path)
        );
    }

    /** 返回本次普通左键或右键对应的动作列表。 */
    public List<String> forClick(boolean rightClick) {
        return rightClick ? this.rightClick : this.leftClick;
    }

    /** 返回左右键是否都没有配置动作。 */
    public boolean isEmpty() {
        return leftClick.isEmpty() && rightClick.isEmpty();
    }

    /** 读取一个动作列表，并拒绝未知动作、空命令或非字符串元素。 */
    private static List<String> readActions(ConfigurationSection root, String key, String path) {
        Object configured = root.get(key);
        if (configured == null) {
            return List.of();
        }
        if (!(configured instanceof List<?> values)) {
            throw new IllegalArgumentException(path + ".actions." + key + " 必须为字符串列表");
        }
        List<String> actions = new ArrayList<>();
        for (Object value : values) {
            if (!(value instanceof String action)) {
                throw new IllegalArgumentException(path + ".actions." + key + " 只能包含字符串");
            }
            String normalized = action.trim();
            validateAction(normalized, path + ".actions." + key);
            actions.add(normalized);
        }
        return actions;
    }

    /** 限制菜单动作类型，避免配置误写被静默忽略。 */
    private static void validateAction(String action, String path) {
        if (action.equalsIgnoreCase("close")) {
            return;
        }
        int separator = action.indexOf(':');
        String type = separator < 0
                ? ""
                : action.substring(0, separator).trim().toLowerCase(Locale.ROOT);
        String command = separator < 0 ? "" : action.substring(separator + 1).trim();
        if ((type.equals("command") || type.equals("console")) && !command.isEmpty()) {
            return;
        }
        throw new IllegalArgumentException(
                path + " 包含无效动作: " + action + "；仅支持 close、command:、console:"
        );
    }
}
