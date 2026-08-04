package org.katacr.kafurnace.papi;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.render.UiVariableFormatter;
import org.katacr.kafurnace.service.FurnaceService;

/** 向 PlaceholderAPI 注册 %kafurnace_熔炉序号_字段% 只读变量。 */
public final class KaFurnacePlaceholderExpansion extends PlaceholderExpansion {
    private final String pluginVersion;
    private final FurnacePlaceholderResolver resolver;

    /** 创建读取当前内存权威快照的 KaFurnace 内部扩展。 */
    public KaFurnacePlaceholderExpansion(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels
    ) {
        this(pluginVersion, furnaces, fuels, FurnaceUpgradeEffects.NONE);
    }

    /** 创建同时应用当前升级倍率的 KaFurnace 内部扩展。 */
    public KaFurnacePlaceholderExpansion(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        this(pluginVersion, furnaces, fuels, upgradeEffects, UiVariableFormatter.defaults());
    }

    /** 创建同时本地化标量并应用可配置时间格式的内部扩展。 */
    public KaFurnacePlaceholderExpansion(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects,
            UiVariableFormatter variableFormatter
    ) {
        this.pluginVersion = pluginVersion;
        this.resolver = new FurnacePlaceholderResolver(furnaces::list, fuels, upgradeEffects, variableFormatter);
    }

    /** 更新 PAPI 显示格式，不重新注册 expansion。 */
    public void updateVariableFormatter(UiVariableFormatter variableFormatter) {
        resolver.updateVariableFormatter(variableFormatter);
    }

    /** 返回 PlaceholderAPI 使用的变量前缀。 */
    @Override
    public String getIdentifier() {
        return "kafurnace";
    }

    /** 返回扩展作者。 */
    @Override
    public String getAuthor() {
        return "katacr";
    }

    /** 返回扩展随插件发布的版本。 */
    @Override
    public String getVersion() {
        return pluginVersion;
    }

    /** 在 PlaceholderAPI 自身重载时保留内部扩展。 */
    @Override
    public boolean persist() {
        return true;
    }

    /** 内部扩展不需要从 eCloud 下载即可注册。 */
    @Override
    public boolean canRegister() {
        return true;
    }

    /** 使用请求上下文中的玩家 UUID 返回指定熔炉字段。 */
    @Override
    public String onRequest(OfflinePlayer player, String parameters) {
        if (player == null) {
            return "";
        }
        String value = resolver.resolve(player.getUniqueId(), parameters, System.currentTimeMillis());
        return value == null ? "" : value;
    }
}
