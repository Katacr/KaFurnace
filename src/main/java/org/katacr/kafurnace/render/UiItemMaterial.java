package org.katacr.kafurnace.render;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.integration.ExternalItemAdapter;

/** 保存一个经过校验的原版、空气或外部 UI 物品来源，并负责创建独立物品实例。 */
public final class UiItemMaterial {
    private static final int EXTERNAL_MAX_STACK_SIZE = 64;
    private static final Logger LOGGER = Logger.getLogger("KaFurnace");
    private static final Set<String> WARNED_EXTERNAL_IDS = ConcurrentHashMap.newKeySet();

    private final String configuredId;
    private final Material vanillaMaterial;

    /** 保存规范化配置 ID；vanillaMaterial 为 null 表示使用外部物品提供方。 */
    private UiItemMaterial(String configuredId, Material vanillaMaterial) {
        this.configuredId = Objects.requireNonNull(configuredId, "configuredId");
        this.vanillaMaterial = vanillaMaterial;
    }

    /** 从已解析的 Bukkit 材质创建 UI 物品来源，供动态原版图标复用统一渲染路径。 */
    public static UiItemMaterial ofVanilla(Material material) {
        Material checked = Objects.requireNonNull(material, "material");
        if (checked != Material.AIR && !checked.isItem()) {
            throw new IllegalArgumentException("不可作为 UI 物品的材质: " + checked);
        }
        return new UiItemMaterial(checked.name(), checked);
    }

    /** 解析原版材质、AIR 或受支持的外部物品 ID，并在配置无效时指出完整路径。 */
    public static UiItemMaterial parse(String value, String path) {
        String trimmed = Objects.requireNonNull(value, "value").trim();
        String vanillaName = trimmed.regionMatches(true, 0, "minecraft:", 0, "minecraft:".length())
                ? trimmed.substring("minecraft:".length())
                : trimmed;
        Material material = Material.matchMaterial(vanillaName.toUpperCase(Locale.ROOT));
        if (material != null) {
            try {
                return ofVanilla(material);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(path + " 包含不可作为物品的材质: " + value, exception);
            }
        }
        String externalId = ExternalItemAdapter.normalizeId(trimmed);
        if (externalId == null) {
            throw new IllegalArgumentException(path + " 包含无效材质或外部物品 ID: " + value);
        }
        return new UiItemMaterial(externalId, null);
    }

    /** 返回规范化后的配置材质或外部物品 ID。 */
    public String configuredId() {
        return configuredId;
    }

    /** 判断该显示来源是否显式要求空槽。 */
    public boolean isAir() {
        return vanillaMaterial == Material.AIR;
    }

    /** 判断该显示来源是否由外部插件提供。 */
    public boolean isExternal() {
        return vanillaMaterial == null;
    }

    /** 返回布局加载阶段允许配置的最大数量。 */
    public int maxStackSize() {
        return vanillaMaterial == null || vanillaMaterial == Material.AIR
                ? EXTERNAL_MAX_STACK_SIZE
                : vanillaMaterial.getMaxStackSize();
    }

    /** 判断动态状态图标是否可覆盖该普通原版材质。 */
    public boolean acceptsMaterialOverride() {
        return vanillaMaterial != null && vanillaMaterial != Material.AIR;
    }

    /** 按玩家上下文创建物品；AIR 或外部物品不可用时返回 null。 */
    public ItemStack create(Player player, int amount) {
        if (isAir()) {
            return null;
        }
        ItemStack item = vanillaMaterial == null
                ? ExternalItemAdapter.create(configuredId, player)
                : new ItemStack(vanillaMaterial);
        if (item == null) {
            warnUnavailableExternalItem();
            return null;
        }
        item.setAmount(Math.max(1, Math.min(amount, item.getMaxStackSize())));
        return item;
    }

    /** 对每个不可用外部 ID 只记录一次警告，避免动态按钮周期刷新刷屏。 */
    private void warnUnavailableExternalItem() {
        if (isExternal() && WARNED_EXTERNAL_IDS.add(configuredId)) {
            LOGGER.warning("无法创建 KaFurnace UI 外部物品 " + configuredId
                    + "，请确认对应插件已启用且物品 ID 存在；该显示槽将保持为空");
        }
    }
}
