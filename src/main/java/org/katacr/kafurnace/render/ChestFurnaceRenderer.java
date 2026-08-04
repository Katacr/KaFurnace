package org.katacr.kafurnace.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.render.FurnaceUiLayout.ButtonDefinition;
import org.katacr.kafurnace.render.FurnaceUiLayout.DynamicType;
import org.katacr.kafurnace.render.FurnaceUiLayout.ItemStyle;

/** 按 Layout 字符矩阵渲染功能槽、升级预留槽和动态信息按钮。 */
public final class ChestFurnaceRenderer {
    private final MessageService messages;
    private final FurnaceUiLayout layout;
    private final UiTextResolver textResolver;
    private final FurnaceFuelRegistry fuels;
    private final FurnaceUpgradeEffects upgradeEffects;
    private final UiVariableFormatter variableFormatter;

    /** 创建不解析外部玩家变量的箱子熔炉渲染器，供无玩家上下文和测试使用。 */
    public ChestFurnaceRenderer(MessageService messages, FurnaceUiLayout layout) {
        this(messages, layout, UiTextResolver.withoutPlayerPlaceholders());
    }

    /** 创建使用状态本地化、已校验布局和玩家变量解析器的箱子熔炉渲染器。 */
    public ChestFurnaceRenderer(
            MessageService messages,
            FurnaceUiLayout layout,
            UiTextResolver textResolver
    ) {
        this(messages, layout, textResolver, fuel -> java.util.Optional.empty());
    }

    /** 创建使用实际燃料规则计算全部燃料可用时间的箱子熔炉渲染器。 */
    public ChestFurnaceRenderer(
            MessageService messages,
            FurnaceUiLayout layout,
            UiTextResolver textResolver,
            FurnaceFuelRegistry fuels
    ) {
        this(messages, layout, textResolver, fuels, FurnaceUpgradeEffects.NONE);
    }

    /** 创建同时应用升级燃料倍率的完整熔炉渲染器。 */
    public ChestFurnaceRenderer(
            MessageService messages,
            FurnaceUiLayout layout,
            UiTextResolver textResolver,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        this(messages, layout, textResolver, fuels, upgradeEffects, UiVariableFormatter.defaults());
    }

    /** 创建同时应用升级倍率和本地化时间格式的完整熔炉渲染器。 */
    public ChestFurnaceRenderer(
            MessageService messages,
            FurnaceUiLayout layout,
            UiTextResolver textResolver,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects,
            UiVariableFormatter variableFormatter
    ) {
        this.messages = messages;
        this.layout = layout;
        this.textResolver = textResolver;
        this.fuels = fuels;
        this.upgradeEffects = upgradeEffects;
        this.variableFormatter = variableFormatter;
    }

    /** 返回当前 Layout 行数对应的顶部库存容量。 */
    public int inventorySize() {
        return layout.inventorySize();
    }

    /** 返回已经解析颜色代码和打开时快照变量的自定义标题。 */
    public String title(FurnaceSnapshot snapshot) {
        return title(null, snapshot);
    }

    /** 返回额外解析玩家 PAPI 上下文的自定义标题。 */
    public String title(Player player, FurnaceSnapshot snapshot) {
        return textResolver.resolve(player, layout.title(), variables(snapshot));
    }

    /** 返回 i 字符的第一个位置，作为第一版活动原料槽。 */
    public int inputSlot() {
        return layout.inputSlots().get(0);
    }

    /** 返回 f 字符的第一个位置，作为第一版活动燃料槽。 */
    public int fuelSlot() {
        return layout.fuelSlots().get(0);
    }

    /** 返回 o 字符的第一个位置，作为第一版活动产物槽。 */
    public int outputSlot() {
        return layout.outputSlots().get(0);
    }

    /** 返回 UI 中按顺序声明的全部原料槽位置。 */
    public List<Integer> inputSlots() {
        return layout.inputSlots();
    }

    /** 返回 UI 中按顺序声明的全部燃料槽位置。 */
    public List<Integer> fuelSlots() {
        return layout.fuelSlots();
    }

    /** 返回 UI 中按顺序声明的全部产物槽位置。 */
    public List<Integer> outputSlots() {
        return layout.outputSlots();
    }

    /** 判断槽位是否为动态熔炉等级信息按钮，并作为升级菜单快捷入口。 */
    public boolean isLevelSlot(int slot) {
        for (ButtonDefinition button : layout.buttons().values()) {
            if (button.dynamic() == DynamicType.LEVEL && layout.positions(button.key()).contains(slot)) {
                return true;
            }
        }
        return false;
    }

    /** 解析详细熔炉普通按钮在本次点击中配置的内置变量和 PAPI。 */
    public List<String> actions(
            Player player,
            int slot,
            boolean rightClick,
            FurnaceSnapshot snapshot
    ) {
        Map<String, String> replacements = variables(snapshot);
        return layout.actionsAt(slot).forClick(rightClick).stream()
                .map(action -> textResolver.resolvePlaceholders(player, action, replacements))
                .toList();
    }

    /** 写入普通按钮及 i/f/o 的升级预留按钮，并清空三个第一版活动槽。 */
    public void initialize(Inventory inventory) {
        initialize(null, inventory);
    }

    /** 使用玩家变量上下文写入普通按钮和升级预留按钮。 */
    public void initialize(Player player, Inventory inventory) {
        for (ButtonDefinition button : layout.buttons().values()) {
            ItemStack rendered = item(player, button.style(), Map.of(), null, 0.0D);
            List<Integer> positions = layout.positions(button.key());
            for (int index = 0; index < positions.size(); index++) {
                inventory.setItem(positions.get(index), copy(rendered));
            }
        }
    }

    /** 使用权威快照刷新三个活动槽及所有声明 dynamic 的信息按钮。 */
    public void render(Inventory inventory, FurnaceSnapshot snapshot) {
        render(null, inventory, snapshot);
    }

    /** 使用玩家变量上下文刷新活动槽和所有动态信息按钮。 */
    public void render(Player player, Inventory inventory, FurnaceSnapshot snapshot) {
        Map<String, String> replacements = variables(snapshot);
        renderStorage(
                player, inventory, layout.inputSlots(), snapshot.inputs(),
                snapshot.upgrades().inputSlotLevel(), layout.buttons().get(FurnaceUiLayout.INPUT_KEY), replacements
        );
        renderStorage(
                player, inventory, layout.fuelSlots(), snapshot.fuels(),
                snapshot.upgrades().fuelSlotLevel(), layout.buttons().get(FurnaceUiLayout.FUEL_KEY), replacements
        );
        renderStorage(
                player, inventory, layout.outputSlots(), snapshot.outputs(),
                snapshot.upgrades().outputSlotLevel(), layout.buttons().get(FurnaceUiLayout.OUTPUT_KEY), replacements
        );
        for (ButtonDefinition button : layout.buttons().values()) {
            if (button.dynamic() == DynamicType.NONE || FurnaceUiLayout.isStorageKey(button.key())) {
                continue;
            }
            Map<String, String> itemReplacements = new LinkedHashMap<>(replacements);
            if (button.dynamic() == DynamicType.COOK) {
                itemReplacements.put("percent", replacements.get("cook_percent"));
            } else if (button.dynamic() == DynamicType.BURN) {
                itemReplacements.put("percent", replacements.get("burn_remaining_percent"));
            }
            UiItemMaterial materialOverride = button.dynamic() == DynamicType.STATE
                    ? layout.stateMaterial(snapshot.state())
                    : button.dynamic() == DynamicType.LEVEL
                            ? UiItemMaterial.ofVanilla(snapshot.type().icon())
                            : null;
            double materialProgress = button.dynamic() == DynamicType.COOK
                    ? snapshot.cookProgress()
                    : button.dynamic() == DynamicType.BURN ? snapshot.burnProgress() : 0.0D;
            ItemStack rendered = item(
                    player,
                    button.style(),
                    itemReplacements,
                    materialOverride,
                    materialProgress
            );
            for (int slot : layout.positions(button.key())) {
                inventory.setItem(slot, copy(rendered));
            }
        }
    }

    /** 写入已解锁逻辑槽，超出等级或布局数量的预留位置继续显示锁定样式。 */
    private void renderStorage(
            Player player,
            Inventory inventory,
            List<Integer> positions,
            List<ItemStack> items,
            int unlocked,
            ButtonDefinition lockedButton,
            Map<String, String> replacements
    ) {
        ItemStack locked = item(player, lockedButton.style(), replacements, null, 0.0D);
        for (int index = 0; index < positions.size(); index++) {
            inventory.setItem(
                    positions.get(index),
                    index < unlocked ? copy(items.get(index)) : copy(locked)
            );
        }
    }

    /** 使用当前绝对时间和本地化状态名称建立完整 UI 变量映射。 */
    private Map<String, String> variables(FurnaceSnapshot snapshot) {
        Map<String, String> values = FurnaceUiVariables.from(
                snapshot,
                messages.colored("inventory.state." + snapshot.state().name().toLowerCase(java.util.Locale.ROOT)),
                System.currentTimeMillis(),
                fuels,
                upgradeEffects
        );
        values.put("furnace_type_name", messages.get(
                "inventory.type." + snapshot.type().name().toLowerCase(java.util.Locale.ROOT)
        ));
        return variableFormatter.format(values);
    }

    /** 按按钮显示样式创建原版或外部物品，并解析颜色和运行时占位符。 */
    private ItemStack item(
            Player player,
            ItemStyle style,
            Map<String, String> replacements,
            UiItemMaterial materialOverride,
            double materialProgress
    ) {
        UiItemMaterial selectedMaterial = style.materialAtProgress(materialProgress);
        if (materialOverride != null && selectedMaterial.acceptsMaterialOverride()) {
            selectedMaterial = materialOverride;
        }
        ItemStack item = selectedMaterial.create(player, style.amount());
        if (item == null) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        meta.setDisplayName(textResolver.resolve(player, style.name(), replacements));
        if (!style.lore().isEmpty()) {
            List<String> lore = new ArrayList<>();
            for (String line : style.lore()) {
                lore.add(textResolver.resolve(player, line, replacements));
            }
            meta.setLore(lore);
        }
        if (style.customModelData() != null) {
            meta.setCustomModelData(style.customModelData());
        }
        item.setItemMeta(meta);
        return item;
    }

    /** 复制可变物品并让 AIR 或不可用外部物品保持空槽。 */
    private ItemStack copy(ItemStack item) {
        return item == null ? null : item.clone();
    }

}
