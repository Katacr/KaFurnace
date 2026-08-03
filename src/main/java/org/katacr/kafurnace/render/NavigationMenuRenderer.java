package org.katacr.kafurnace.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.render.NavigationUiLayout.ButtonDefinition;
import org.katacr.kafurnace.render.NavigationUiLayout.ItemStyle;
import org.katacr.kafurnace.config.UpgradeConfigService;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.PaymentPrice;
import org.katacr.kafurnace.upgrade.UpgradeSettings;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService;

/** 渲染玩家熔炉列表主菜单和单座熔炉类型升级菜单。 */
public final class NavigationMenuRenderer {
    private final MessageService messages;
    private final NavigationUiLayout mainLayout;
    private final NavigationUiLayout upgradeLayout;
    private final UiTextResolver textResolver;
    private final FurnaceFuelRegistry fuels;
    private final UpgradeConfigService upgradeConfigs;
    private final UpgradeTransactionService upgradeTransactions;

    /** 创建不解析外部玩家变量的导航渲染器，供无玩家上下文和测试使用。 */
    public NavigationMenuRenderer(
            MessageService messages,
            NavigationUiLayout mainLayout,
            NavigationUiLayout upgradeLayout
    ) {
        this(messages, mainLayout, upgradeLayout, UiTextResolver.withoutPlayerPlaceholders());
    }

    /** 创建使用两份已校验布局和玩家变量解析器的导航菜单渲染器。 */
    public NavigationMenuRenderer(
            MessageService messages,
            NavigationUiLayout mainLayout,
            NavigationUiLayout upgradeLayout,
            UiTextResolver textResolver
    ) {
        this(messages, mainLayout, upgradeLayout, textResolver, fuel -> java.util.Optional.empty(), null, null);
    }

    /** 创建可在导航菜单自定义文本中计算全部燃料时间的渲染器。 */
    public NavigationMenuRenderer(
            MessageService messages,
            NavigationUiLayout mainLayout,
            NavigationUiLayout upgradeLayout,
            UiTextResolver textResolver,
            FurnaceFuelRegistry fuels
    ) {
        this(messages, mainLayout, upgradeLayout, textResolver, fuels, null, null);
    }

    /** 创建能够显示价格、下一级和提供者可用状态的完整导航渲染器。 */
    public NavigationMenuRenderer(
            MessageService messages,
            NavigationUiLayout mainLayout,
            NavigationUiLayout upgradeLayout,
            UiTextResolver textResolver,
            FurnaceFuelRegistry fuels,
            UpgradeConfigService upgradeConfigs,
            UpgradeTransactionService upgradeTransactions
    ) {
        this.messages = messages;
        this.mainLayout = mainLayout;
        this.upgradeLayout = upgradeLayout;
        this.textResolver = textResolver;
        this.fuels = fuels;
        this.upgradeConfigs = upgradeConfigs;
        this.upgradeTransactions = upgradeTransactions;
    }

    /** 返回主菜单容量。 */
    public int mainSize() {
        return mainLayout.inventorySize();
    }

    /** 返回主菜单标题。 */
    public String mainTitle(int owned, int maximum) {
        return mainTitle(null, owned, maximum);
    }

    /** 返回额外解析玩家 PAPI 上下文的主菜单标题。 */
    public String mainTitle(Player player, int owned, int maximum) {
        return textResolver.resolve(player, mainLayout.title(), countVariables(owned, maximum));
    }

    /** 返回主菜单中按顺序承载熔炉列表的位置。 */
    public List<Integer> furnaceSlots() {
        return mainLayout.positions('f');
    }

    /** 判断槽位是否为购买按钮。 */
    public boolean isPurchaseSlot(int slot) {
        return mainLayout.positions('b').contains(slot);
    }

    /** 判断槽位是否为升级入口按钮。 */
    public boolean isUpgradeSlot(int slot) {
        return mainLayout.positions('u').contains(slot);
    }

    /** 初始化并渲染主菜单的背景、操作按钮、已拥有熔炉和空位。 */
    public void renderMain(Inventory inventory, List<FurnaceSnapshot> furnaces, int maximum) {
        renderMain(null, inventory, furnaces, maximum);
    }

    /** 使用玩家变量上下文渲染主菜单全部内容。 */
    public void renderMain(
            Player player,
            Inventory inventory,
            List<FurnaceSnapshot> furnaces,
            int maximum
    ) {
        int owned = furnaces.size();
        Map<String, String> counts = countVariables(owned, maximum);
        for (ButtonDefinition button : mainLayout.buttons().values()) {
            if (button.key() == 'f') {
                continue;
            }
            ItemStack rendered = item(player, button.style(), counts, null);
            for (int slot : mainLayout.positions(button.key())) {
                inventory.setItem(slot, rendered.clone());
            }
        }

        ButtonDefinition furnaceButton = mainLayout.button('f');
        List<Integer> positions = furnaceSlots();
        for (int index = 0; index < positions.size(); index++) {
            if (index < furnaces.size()) {
                FurnaceSnapshot snapshot = furnaces.get(index);
                Map<String, String> values = furnaceVariables(snapshot, owned, maximum);
                inventory.setItem(
                        positions.get(index),
                        item(player, furnaceButton.style(), values, snapshot.type().icon())
                );
            } else {
                Map<String, String> values = new LinkedHashMap<>(counts);
                values.put("slot_index", Integer.toString(index + 1));
                inventory.setItem(
                        positions.get(index),
                        item(player, furnaceButton.emptyStyle(), values, null)
                );
            }
        }
    }

    /** 返回升级菜单容量。 */
    public int upgradeSize() {
        return upgradeLayout.inventorySize();
    }

    /** 返回指定熔炉的升级菜单标题。 */
    public String upgradeTitle(FurnaceSnapshot snapshot) {
        return upgradeTitle(null, snapshot);
    }

    /** 返回额外解析玩家 PAPI 上下文的升级菜单标题。 */
    public String upgradeTitle(Player player, FurnaceSnapshot snapshot) {
        return textResolver.resolve(player, upgradeLayout.title(), furnaceVariables(snapshot, 0, 0));
    }

    /** 初始化升级菜单并显示当前熔炉信息。 */
    public void renderUpgrade(Inventory inventory, FurnaceSnapshot snapshot) {
        renderUpgrade(null, inventory, snapshot);
    }

    /** 使用玩家变量上下文渲染升级菜单。 */
    public void renderUpgrade(Player player, Inventory inventory, FurnaceSnapshot snapshot) {
        Map<String, String> values = furnaceVariables(snapshot, 0, 0);
        for (ButtonDefinition button : upgradeLayout.buttons().values()) {
            ItemStack rendered = item(player, button.style(), values, null);
            for (int slot : upgradeLayout.positions(button.key())) {
                inventory.setItem(slot, rendered.clone());
            }
        }
    }

    /** 把升级菜单槽位映射为目标设备类型。 */
    public FurnaceType upgradeTypeAt(int slot) {
        if (upgradeLayout.positions('n').contains(slot)) {
            return FurnaceType.FURNACE;
        }
        if (upgradeLayout.positions('b').contains(slot)) {
            return FurnaceType.BLAST_FURNACE;
        }
        if (upgradeLayout.positions('s').contains(slot)) {
            return FurnaceType.SMOKER;
        }
        return null;
    }

    /** 判断升级菜单槽位是否为返回按钮。 */
    public boolean isReturnSlot(int slot) {
        return upgradeLayout.positions('r').contains(slot);
    }

    /** 创建主菜单持有数量变量。 */
    private Map<String, String> countVariables(int owned, int maximum) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("owned", Integer.toString(owned));
        values.put("max", Integer.toString(maximum));
        values.put("remaining_slots", Integer.toString(Math.max(0, maximum - owned)));
        int nextIndex = owned >= maximum ? 0 : owned + 1;
        values.put("next_furnace_index", nextIndex == 0 ? "-" : Integer.toString(nextIndex));
        if (upgradeConfigs != null && nextIndex >= 2) {
            putPrice(values, "furnace_purchase", upgradeConfigs.current().furnacePrice(nextIndex));
        } else {
            putUnavailablePrice(values, "furnace_purchase");
        }
        return values;
    }

    /** 创建单座熔炉状态、类型、物品和时间变量。 */
    private Map<String, String> furnaceVariables(FurnaceSnapshot snapshot, int owned, int maximum) {
        Map<String, String> values = new LinkedHashMap<>(FurnaceUiVariables.from(
                snapshot,
                messages.colored("inventory.state." + snapshot.state().name().toLowerCase(java.util.Locale.ROOT)),
                System.currentTimeMillis(),
                fuels,
                upgradeConfigs == null
                        ? org.katacr.kafurnace.furnace.FurnaceUpgradeEffects.NONE
                        : upgradeConfigs
        ));
        values.putAll(countVariables(owned, maximum));
        values.put("furnace_type_name", messages.get(
                "inventory.type." + snapshot.type().name().toLowerCase(java.util.Locale.ROOT)
        ));
        putUpgradeVariables(values, snapshot);
        return values;
    }

    /** 把五类等级、三类能力和三种目标类型价格写入升级菜单变量。 */
    private void putUpgradeVariables(Map<String, String> values, FurnaceSnapshot snapshot) {
        if (upgradeConfigs == null) {
            return;
        }
        UpgradeSettings settings = upgradeConfigs.current();
        for (FurnaceUpgradeType type : FurnaceUpgradeType.values()) {
            String prefix = type.configKey();
            int current = snapshot.upgrades().level(type);
            int next = Math.min(UpgradeSettings.MAX_LEVEL, current + 1);
            values.put(prefix + "_level", Integer.toString(current));
            values.put(prefix + "_next_level", current >= UpgradeSettings.MAX_LEVEL ? "-" : Integer.toString(next));
            values.put(prefix + "_maxed", Boolean.toString(current >= UpgradeSettings.MAX_LEVEL));
            if (current < UpgradeSettings.MAX_LEVEL) {
                putPrice(values, prefix, settings.upgradeLevel(type, next).price());
            } else {
                putUnavailablePrice(values, prefix);
            }
        }
        for (FurnaceUnlockType type : FurnaceUnlockType.values()) {
            String prefix = type.configKey();
            values.put(prefix + "_enabled", Boolean.toString(snapshot.upgrades().unlocked(type)));
            putPrice(values, prefix, settings.unlockPrice(type));
        }
        for (FurnaceType type : FurnaceType.values()) {
            putPrice(values, "type_" + type.name().toLowerCase(java.util.Locale.ROOT), settings.typePrice(type));
        }
    }

    /** 写入一个价格的提供者、金额和当前可用状态。 */
    private void putPrice(Map<String, String> values, String prefix, PaymentPrice price) {
        values.put(prefix + "_provider", price.provider().configKey());
        values.put(prefix + "_price", price.displayAmount());
        values.put(
                prefix + "_provider_available",
                Boolean.toString(upgradeTransactions != null && upgradeTransactions.providerAvailable(price.provider()))
        );
    }

    /** 写入达到上限或无购买目标时使用的空价格变量。 */
    private void putUnavailablePrice(Map<String, String> values, String prefix) {
        values.put(prefix + "_provider", "-");
        values.put(prefix + "_price", "-");
        values.put(prefix + "_provider_available", "false");
    }

    /** 把升级菜单槽位映射为五类逐级属性。 */
    public FurnaceUpgradeType furnaceUpgradeAt(int slot) {
        if (upgradeLayout.positions('i').contains(slot)) return FurnaceUpgradeType.INPUT_SLOT;
        if (upgradeLayout.positions('f').contains(slot)) return FurnaceUpgradeType.FUEL_SLOT;
        if (upgradeLayout.positions('o').contains(slot)) return FurnaceUpgradeType.OUTPUT_SLOT;
        if (upgradeLayout.positions('e').contains(slot)) return FurnaceUpgradeType.FUEL_EFFICIENCY;
        if (upgradeLayout.positions('v').contains(slot)) return FurnaceUpgradeType.SMELTING_SPEED;
        return null;
    }

    /** 把升级菜单槽位映射为三类永久能力。 */
    public FurnaceUnlockType furnaceUnlockAt(int slot) {
        if (upgradeLayout.positions('l').contains(slot)) return FurnaceUnlockType.OFFLINE_SMELTING;
        if (upgradeLayout.positions('a').contains(slot)) return FurnaceUnlockType.AUTO_OUTPUT_DELIVERY;
        if (upgradeLayout.positions('c').contains(slot)) return FurnaceUnlockType.COMPLETION_NOTIFICATION;
        return null;
    }

    /** 按样式、变量和可选材质覆盖创建显示物品。 */
    private ItemStack item(
            Player player,
            ItemStyle style,
            Map<String, String> replacements,
            Material materialOverride
    ) {
        Material material = materialOverride == null ? style.material() : materialOverride;
        ItemStack item = new ItemStack(material, style.amount());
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

}
