package org.katacr.kafurnace.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** 保存主菜单或升级菜单的不可变字符矩阵及按钮样式。 */
public final class NavigationUiLayout {
    private final int inventorySize;
    private final String title;
    private final Map<Character, List<Integer>> positions;
    private final Map<Character, ButtonDefinition> buttons;

    /** 创建已经过字符数量和按钮映射校验的导航布局。 */
    private NavigationUiLayout(
            int inventorySize,
            String title,
            Map<Character, List<Integer>> positions,
            Map<Character, ButtonDefinition> buttons
    ) {
        this.inventorySize = inventorySize;
        this.title = title;
        Map<Character, List<Integer>> immutablePositions = new LinkedHashMap<>();
        positions.forEach((key, value) -> immutablePositions.put(key, List.copyOf(value)));
        this.positions = Collections.unmodifiableMap(immutablePositions);
        this.buttons = Collections.unmodifiableMap(new LinkedHashMap<>(buttons));
    }

    /** 读取要求 f/b 的主菜单布局，其中 f 最多提供十个列表位置。 */
    public static NavigationUiLayout main(YamlConfiguration config) {
        NavigationUiLayout layout = parse(config);
        layout.requireCount('f', 1, 10, "熔炉列表");
        layout.requireCount('b', 1, 54, "购买按钮");
        layout.rejectActions('f', "熔炉列表");
        layout.rejectActions('b', "购买按钮");
        ButtonDefinition furnace = layout.buttons.get('f');
        if (furnace == null || furnace.emptyStyle() == null) {
            throw new IllegalArgumentException("主菜单 button.f 缺少 empty-display");
        }
        return layout;
    }

    /** 读取要求 n/b/s/r 的升级菜单；五类等级和三类解锁按钮允许用户按需布局。 */
    public static NavigationUiLayout upgrade(YamlConfiguration config) {
        NavigationUiLayout layout = parse(config);
        layout.requireCount('n', 1, 54, "普通熔炉按钮");
        layout.requireCount('b', 1, 54, "高炉按钮");
        layout.requireCount('s', 1, 54, "烟熏炉按钮");
        layout.requireCount('r', 1, 54, "返回按钮");
        layout.requireCount('i', 0, 1, "原料槽升级");
        layout.requireCount('f', 0, 1, "燃料槽升级");
        layout.requireCount('o', 0, 1, "产物槽升级");
        layout.requireCount('e', 0, 1, "燃料效率升级");
        layout.requireCount('v', 0, 1, "熔炼速度升级");
        layout.requireCount('l', 0, 1, "离线熔炼解锁");
        layout.requireCount('a', 0, 1, "自动配送解锁");
        layout.requireCount('c', 0, 1, "完成通知解锁");
        for (char key : new char[]{'n', 'b', 's', 'r', 'i', 'f', 'o', 'e', 'v', 'l', 'a', 'c'}) {
            layout.rejectActions(key, "升级功能按钮");
        }
        return layout;
    }

    /** 从通用 Layout、title 和 button 节点解析导航菜单。 */
    private static NavigationUiLayout parse(YamlConfiguration config) {
        Objects.requireNonNull(config, "config");
        List<String> rows = config.getStringList("Layout");
        if (rows.isEmpty() || rows.size() > 6) {
            throw new IllegalArgumentException("Layout 必须包含 1 到 6 行");
        }
        Map<Character, List<Integer>> positions = new LinkedHashMap<>();
        for (int row = 0; row < rows.size(); row++) {
            String line = rows.get(row);
            if (line.length() != 9) {
                throw new IllegalArgumentException("Layout 第 " + (row + 1) + " 行必须恰好包含 9 个字符");
            }
            for (int column = 0; column < line.length(); column++) {
                char key = line.charAt(column);
                if (key != ' ') {
                    positions.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row * 9 + column);
                }
            }
        }

        ConfigurationSection buttonRoot = requiredSection(config, "button");
        Map<Character, ButtonDefinition> buttons = new LinkedHashMap<>();
        for (char key : positions.keySet()) {
            ConfigurationSection section = buttonRoot.getConfigurationSection(String.valueOf(key));
            if (section == null) {
                throw new IllegalArgumentException("Layout 字符 " + key + " 缺少 button.\"" + key + "\" 定义");
            }
            ItemStyle style = readStyle(requiredSection(section, "display"), "button." + key + ".display");
            ConfigurationSection empty = section.getConfigurationSection("empty-display");
            buttons.put(key, new ButtonDefinition(
                    key,
                    style,
                    empty == null ? null : readStyle(empty, "button." + key + ".empty-display"),
                    UiButtonActions.read(section, "button." + key)
            ));
        }
        return new NavigationUiLayout(
                rows.size() * 9,
                requiredString(config, "title"),
                positions,
                buttons
        );
    }

    /** 校验指定功能字符的出现次数。 */
    private void requireCount(char key, int minimum, int maximum, String name) {
        int count = positions(key).size();
        if (count < minimum || count > maximum) {
            throw new IllegalArgumentException(
                    "Layout 中 " + key + "（" + name + "）必须出现 " + minimum + " 到 " + maximum + " 次"
            );
        }
    }

    /** 返回菜单容量。 */
    public int inventorySize() {
        return inventorySize;
    }

    /** 返回菜单标题模板。 */
    public String title() {
        return title;
    }

    /** 返回字符按行列顺序对应的全部槽位。 */
    public List<Integer> positions(char key) {
        return positions.getOrDefault(key, List.of());
    }

    /** 返回 Layout 中全部按钮定义。 */
    public Map<Character, ButtonDefinition> buttons() {
        return buttons;
    }

    /** 返回指定字符的按钮定义。 */
    public ButtonDefinition button(char key) {
        ButtonDefinition definition = buttons.get(key);
        if (definition == null) {
            throw new IllegalArgumentException("布局中不存在按钮字符: " + key);
        }
        return definition;
    }

    /** 返回指定槽位普通按钮的左右键动作；没有动作时返回空定义。 */
    public UiButtonActions actionsAt(int slot) {
        for (Map.Entry<Character, List<Integer>> entry : positions.entrySet()) {
            if (entry.getValue().contains(slot)) {
                return buttons.get(entry.getKey()).actions();
            }
        }
        return UiButtonActions.EMPTY;
    }

    /** 拒绝给插件保留功能按钮附加自定义动作，避免一次点击执行两套事务。 */
    private void rejectActions(char key, String name) {
        ButtonDefinition button = buttons.get(key);
        if (button != null && !button.actions().isEmpty()) {
            throw new IllegalArgumentException("button." + key + "（" + name + "）不允许配置 actions");
        }
    }

    /** 读取一个按钮显示物品，支持原版、空气和软依赖自定义物品来源。 */
    private static ItemStyle readStyle(ConfigurationSection section, String path) {
        UiItemMaterial material = UiItemMaterial.parse(
                requiredString(section, "material"), path + ".material"
        );
        int amount = section.getInt("amount", 1);
        if (amount < 1 || amount > material.maxStackSize()) {
            throw new IllegalArgumentException(path + ".amount 超出材质堆叠范围");
        }
        String name = section.getString("name", " ");
        List<String> lore = section.getStringList("lore");
        Integer customModelData = section.contains("custom-model-data")
                ? section.getInt("custom-model-data")
                : null;
        return new ItemStyle(material, amount, name == null ? " " : name, lore, customModelData);
    }

    /** 读取必需字符串配置。 */
    private static String requiredString(ConfigurationSection section, String path) {
        String value = section.getString(path);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缺少或为空的配置键: " + path);
        }
        return value;
    }

    /** 读取必需配置节。 */
    private static ConfigurationSection requiredSection(ConfigurationSection section, String path) {
        ConfigurationSection child = section.getConfigurationSection(path);
        if (child == null) {
            throw new IllegalArgumentException("缺少配置节: " + path);
        }
        return child;
    }

    /** 保存一个导航字符的已拥有和可选空槽样式。 */
    public record ButtonDefinition(
            char key,
            ItemStyle style,
            ItemStyle emptyStyle,
            UiButtonActions actions
    ) {
        /** 拒绝缺失的主显示样式。 */
        public ButtonDefinition {
            style = Objects.requireNonNull(style, "style");
            actions = Objects.requireNonNull(actions, "actions");
        }
    }

    /** 保存导航菜单显示物品的全部可配置属性。 */
    public record ItemStyle(
            UiItemMaterial material,
            int amount,
            String name,
            List<String> lore,
            Integer customModelData
    ) {
        /** 复制 Lore 并拒绝空参数。 */
        public ItemStyle {
            material = Objects.requireNonNull(material, "material");
            name = Objects.requireNonNull(name, "name");
            lore = List.copyOf(Objects.requireNonNull(lore, "lore"));
        }
    }
}
