package org.katacr.kafurnace.papi;

import me.clip.placeholderapi.PlaceholderAPI;
import org.katacr.kafurnace.furnace.FurnaceFuelRegistry;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.render.UiTextResolver;
import org.katacr.kafurnace.render.UiVariableFormatter;
import org.katacr.kafurnace.service.FurnaceService;

/** 隔离仅在 PlaceholderAPI 已启用时才允许加载的可选依赖代码。 */
public final class PapiIntegration {
    private final KaFurnacePlaceholderExpansion expansion;

    /** 保存已经成功注册的内部扩展。 */
    private PapiIntegration(KaFurnacePlaceholderExpansion expansion) {
        this.expansion = expansion;
    }

    /** 注册 KaFurnace 内部扩展；标识冲突时返回 null。 */
    public static PapiIntegration register(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels
    ) {
        return register(pluginVersion, furnaces, fuels, FurnaceUpgradeEffects.NONE);
    }

    /** 注册同时计算升级倍率变量的 KaFurnace 内部扩展。 */
    public static PapiIntegration register(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects
    ) {
        return register(pluginVersion, furnaces, fuels, upgradeEffects, UiVariableFormatter.defaults());
    }

    /** 注册同时本地化标量并应用可配置时间格式的 KaFurnace 内部扩展。 */
    public static PapiIntegration register(
            String pluginVersion,
            FurnaceService furnaces,
            FurnaceFuelRegistry fuels,
            FurnaceUpgradeEffects upgradeEffects,
            UiVariableFormatter variableFormatter
    ) {
        KaFurnacePlaceholderExpansion expansion = new KaFurnacePlaceholderExpansion(
                pluginVersion,
                furnaces,
                fuels,
                upgradeEffects,
                variableFormatter
        );
        return expansion.register() ? new PapiIntegration(expansion) : null;
    }

    /** 更新已注册扩展的语言和时间显示格式。 */
    public void updateVariableFormatter(UiVariableFormatter variableFormatter) {
        expansion.updateVariableFormatter(variableFormatter);
    }

    /** 创建把 UI 文本交给 PlaceholderAPI 处理的玩家变量解析器。 */
    public UiTextResolver textResolver() {
        return UiTextResolver.withPlayerPlaceholders(PlaceholderAPI::setPlaceholders);
    }

    /** 在插件停用或启用失败时注销内部扩展，避免保留旧服务引用。 */
    public void unregister() {
        if (expansion.isRegistered()) {
            expansion.unregister();
        }
    }
}
