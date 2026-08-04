package org.katacr.kafurnace.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.katacr.kafurnace.furnace.FurnaceState;

/** 保存从 ui/furnace.yml 的字符矩阵解析得到的不可变箱子布局。 */
public final class FurnaceUiLayout {
    public static final char INPUT_KEY = 'i';
    public static final char FUEL_KEY = 'f';
    public static final char OUTPUT_KEY = 'o';
    public static final int MAX_RESERVED_SLOTS = 6;

    private final int inventorySize;
    private final String title;
    private final Map<Character, List<Integer>> positions;
    private final Map<Character, ButtonDefinition> buttons;
    private final Map<FurnaceState, UiItemMaterial> stateMaterials;

    /** 创建经过行宽、关键字数量和按钮定义校验的不可变布局。 */
    private FurnaceUiLayout(
            int inventorySize,
            String title,
            Map<Character, List<Integer>> positions,
            Map<Character, ButtonDefinition> buttons,
            Map<FurnaceState, UiItemMaterial> stateMaterials
    ) {
        this.inventorySize = inventorySize;
        this.title = title;
        this.positions = immutablePositions(positions);
        this.buttons = Collections.unmodifiableMap(new LinkedHashMap<>(buttons));
        this.stateMaterials = Collections.unmodifiableMap(new EnumMap<>(stateMaterials));
    }

    /** 从 Layout 字符矩阵及 button 映射读取一个可安全打开的箱子布局。 */
    public static FurnaceUiLayout from(YamlConfiguration config) {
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
        validateReservedKey(positions, INPUT_KEY, "输入");
        validateReservedKey(positions, FUEL_KEY, "燃料");
        validateReservedKey(positions, OUTPUT_KEY, "输出");

        ConfigurationSection buttonRoot = requiredSection(config, "button");
        Map<Character, ButtonDefinition> buttons = new LinkedHashMap<>();
        for (char key : positions.keySet()) {
            Object configured = buttonRoot.getValues(false).get(String.valueOf(key));
            if (!(configured instanceof ConfigurationSection section)) {
                throw new IllegalArgumentException("Layout 字符 " + key + " 缺少 button.\"" + key + "\" 定义");
            }
            DynamicType dynamic = DynamicType.parse(section.getString("dynamic", "none"), key);
            if (isStorageKey(key) && dynamic != DynamicType.NONE) {
                throw new IllegalArgumentException("保留字符 " + key + " 不允许配置 dynamic");
            }
            UiButtonActions actions = UiButtonActions.read(section, "button." + key);
            if (isStorageKey(key) && !actions.isEmpty()) {
                throw new IllegalArgumentException("保留字符 " + key + " 不允许配置 actions");
            }
            if (dynamic != DynamicType.NONE && !actions.isEmpty()) {
                throw new IllegalArgumentException(
                        "button." + key + " 已配置 dynamic，不允许同时配置 actions"
                );
            }
            buttons.put(key, new ButtonDefinition(
                    key,
                    dynamic,
                    readStyle(
                            requiredSection(section, "display"),
                            "button." + key + ".display",
                            dynamic
                    ),
                    actions
            ));
        }

        Map<FurnaceState, UiItemMaterial> stateMaterials = readStateMaterials(
                requiredSection(config, "state-materials")
        );
        return new FurnaceUiLayout(
                rows.size() * 9,
                requiredString(config, "title"),
                positions,
                buttons,
                stateMaterials
        );
    }

    /** 返回由 Layout 行数确定的顶部库存容量。 */
    public int inventorySize() {
        return inventorySize;
    }

    /** 返回支持颜色代码和内置变量的界面标题模板。 */
    public String title() {
        return title;
    }

    /** 返回原料保留位置，第一个元素是第一版活动槽。 */
    public List<Integer> inputSlots() {
        return positions(INPUT_KEY);
    }

    /** 返回燃料保留位置，第一个元素是第一版活动槽。 */
    public List<Integer> fuelSlots() {
        return positions(FUEL_KEY);
    }

    /** 返回输出保留位置，第一个元素是第一版活动槽。 */
    public List<Integer> outputSlots() {
        return positions(OUTPUT_KEY);
    }

    /** 返回指定布局字符按行列顺序对应的全部槽位。 */
    public List<Integer> positions(char key) {
        return positions.getOrDefault(key, List.of());
    }

    /** 返回所有出现在 Layout 中的按钮显示定义。 */
    public Map<Character, ButtonDefinition> buttons() {
        return buttons;
    }

    /** 返回指定槽位普通按钮的左右键动作；存储槽和动态按钮始终为空。 */
    public UiButtonActions actionsAt(int slot) {
        for (Map.Entry<Character, List<Integer>> entry : positions.entrySet()) {
            if (entry.getValue().contains(slot)) {
                return buttons.get(entry.getKey()).actions();
            }
        }
        return UiButtonActions.EMPTY;
    }

    /** 返回当前熔炉状态对应的原版或外部插件图标来源。 */
    public UiItemMaterial stateMaterial(FurnaceState state) {
        return stateMaterials.get(state);
    }

    /** 判断一个布局字符是否为 KaFurnace 固定功能槽关键字。 */
    public static boolean isStorageKey(char key) {
        return key == INPUT_KEY || key == FUEL_KEY || key == OUTPUT_KEY;
    }

    /** 校验 i、f、o 必须各出现一到六次。 */
    private static void validateReservedKey(Map<Character, List<Integer>> positions, char key, String name) {
        int count = positions.getOrDefault(key, List.of()).size();
        if (count < 1 || count > MAX_RESERVED_SLOTS) {
            throw new IllegalArgumentException(
                    "Layout 中 " + key + "（" + name + "）必须出现 1 到 " + MAX_RESERVED_SLOTS + " 次"
            );
        }
    }

    /** 读取每个稳定运行状态的原版、空气或外部插件图标来源。 */
    private static Map<FurnaceState, UiItemMaterial> readStateMaterials(ConfigurationSection root) {
        Map<FurnaceState, UiItemMaterial> result = new EnumMap<>(FurnaceState.class);
        for (FurnaceState state : FurnaceState.values()) {
            String path = state.name().toLowerCase(Locale.ROOT);
            result.put(state, UiItemMaterial.parse(
                    requiredString(root, path),
                    root.getCurrentPath() + "." + path
            ));
        }
        return result;
    }

    /** 读取按钮物品来源、数量、名称、Lore 和可选的 CustomModelData。 */
    private static ItemStyle readStyle(
            ConfigurationSection section,
            String path,
            DynamicType dynamic
    ) {
        List<UiItemMaterial> materials = readDisplayMaterials(section, path + ".material", dynamic);
        int amount = section.getInt("amount", 1);
        if (amount < 1 || materials.stream().anyMatch(material -> amount > material.maxStackSize())) {
            throw new IllegalArgumentException(path + ".amount 超出材质堆叠范围");
        }
        String name = section.getString("name", " ");
        List<String> lore = section.getStringList("lore");
        Integer customModelData = section.contains("custom-model-data")
                ? section.getInt("custom-model-data")
                : null;
        return new ItemStyle(materials, amount, name == null ? " " : name, lore, customModelData);
    }

    /** 读取单个材质或 cook/burn 使用的任意长度非空材质列表。 */
    private static List<UiItemMaterial> readDisplayMaterials(
            ConfigurationSection section,
            String path,
            DynamicType dynamic
    ) {
        Object configured = section.get("material");
        if (configured instanceof String value && !value.isBlank()) {
            return List.of(UiItemMaterial.parse(value, path));
        }
        if (!(configured instanceof List<?> values) || values.isEmpty()) {
            throw new IllegalArgumentException("缺少、为空或类型错误的配置键: " + path);
        }
        if (dynamic != DynamicType.COOK && dynamic != DynamicType.BURN) {
            throw new IllegalArgumentException(path + " 仅在 dynamic 为 cook 或 burn 时允许使用列表");
        }
        List<UiItemMaterial> materials = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            Object value = values.get(index);
            if (!(value instanceof String materialId) || materialId.isBlank()) {
                throw new IllegalArgumentException(path + " 第 " + (index + 1) + " 项必须是非空字符串");
            }
            materials.add(UiItemMaterial.parse(materialId, path + "[" + index + "]"));
        }
        return List.copyOf(materials);
    }

    /** 读取必需的非空配置字符串。 */
    private static String requiredString(ConfigurationSection config, String path) {
        String value = config.getString(path);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缺少或为空的配置键: " + path);
        }
        return value;
    }

    /** 读取必需配置节并在类型错误时提供明确路径。 */
    private static ConfigurationSection requiredSection(ConfigurationSection config, String path) {
        ConfigurationSection section = config.getConfigurationSection(path);
        if (section == null) {
            throw new IllegalArgumentException("缺少配置节: " + path);
        }
        return section;
    }

    /** 深复制字符槽位映射，防止外部修改布局顺序和内容。 */
    private static Map<Character, List<Integer>> immutablePositions(Map<Character, List<Integer>> source) {
        Map<Character, List<Integer>> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, List.copyOf(value)));
        return Collections.unmodifiableMap(result);
    }

    /** 定义按钮是否需要按熔炉快照动态刷新。 */
    public enum DynamicType {
        NONE,
        LEVEL,
        STATE,
        COMPLETED,
        COOK,
        BURN,
        VARIABLES;

        /** 从 UI 配置读取动态类型并对未知值给出明确错误。 */
        private static DynamicType parse(String value, char key) {
            try {
                return valueOf((value == null ? "none" : value).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("button." + key + ".dynamic 包含未知类型: " + value);
            }
        }
    }

    /** 保存一个 Layout 字符对应的动态类型和显示样式。 */
    public record ButtonDefinition(
            char key,
            DynamicType dynamic,
            ItemStyle style,
            UiButtonActions actions
    ) {
        /** 拒绝空参数，保持按钮定义完整。 */
        public ButtonDefinition {
            dynamic = Objects.requireNonNull(dynamic, "dynamic");
            style = Objects.requireNonNull(style, "style");
            actions = Objects.requireNonNull(actions, "actions");
        }
    }

    /** 保存用户可配置的基础物品显示属性。 */
    public record ItemStyle(
            List<UiItemMaterial> materials,
            int amount,
            String name,
            List<String> lore,
            Integer customModelData
    ) {
        /** 复制 Lore 并拒绝空参数，保持样式不可变。 */
        public ItemStyle {
            materials = List.copyOf(Objects.requireNonNull(materials, "materials"));
            if (materials.isEmpty()) {
                throw new IllegalArgumentException("materials must not be empty");
            }
            name = Objects.requireNonNull(name, "name");
            lore = List.copyOf(Objects.requireNonNull(lore, "lore"));
        }

        /** 返回单材质模式或初始化状态使用的首个图标。 */
        public UiItemMaterial material() {
            return materials.get(0);
        }

        /** 按零到一进度和实际列表长度等分选择对应图标。 */
        public UiItemMaterial materialAtProgress(double progress) {
            double clamped = Double.isFinite(progress)
                    ? Math.max(0.0D, Math.min(1.0D, progress))
                    : 0.0D;
            int index = Math.min(materials.size() - 1, (int) Math.floor(clamped * materials.size()));
            return materials.get(index);
        }
    }
}
