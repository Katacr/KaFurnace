package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

/** 验证 UI 内置变量、玩家占位符与传统颜色代码使用稳定解析顺序。 */
class UiTextResolverTest {
    /** 验证 PAPI 接收已替换内置变量的文本，且其返回颜色代码也会生效。 */
    @Test
    void resolvesBuiltInsThenPlayerPlaceholdersThenColors() {
        AtomicReference<String> received = new AtomicReference<>();
        UiTextResolver resolver = UiTextResolver.withPlayerPlaceholders((player, value) -> {
            received.set(value);
            return value.replace("%player_name%", "Alex").replace("%external_color%", "&a外部颜色");
        });

        String result = resolver.resolve(
                player(),
                "&7{state} %player_name% %external_color%",
                Map.of("state", "RUNNING")
        );

        assertEquals("&7RUNNING %player_name% %external_color%", received.get());
        assertEquals("§7RUNNING Alex §a外部颜色", result);
    }

    /** 验证命令动作只解析内置变量和 PAPI，不转换颜色代码或资源包字形。 */
    @Test
    void resolvesActionPlaceholdersWithoutFormattingCommandText() {
        UiTextResolver resolver = UiTextResolver.withPlayerPlaceholders(
                (player, value) -> value.replace("%player_name%", "Alex")
        );

        assertEquals(
                "command: warp Alex 3 &a",
                resolver.resolvePlaceholders(
                        player(),
                        "command: warp %player_name% {furnace_index} &a",
                        Map.of("furnace_index", "3")
                )
        );
    }

    /** 没有玩家上下文时跳过外部解析，但仍处理内置变量和颜色代码。 */
    @Test
    void skipsPlayerPlaceholdersWithoutPlayerContext() {
        UiTextResolver resolver = UiTextResolver.withPlayerPlaceholders((player, value) -> "unexpected");

        assertEquals(
                "§bIDLE %player_name%",
                resolver.resolve(null, "&b{state} %player_name%", Map.of("state", "IDLE"))
        );
    }

    /** 验证字形转换接收 PAPI 结果，且字形返回的颜色代码最后才转换。 */
    @Test
    void resolvesExternalGlyphsAfterPlaceholdersAndBeforeColors() {
        AtomicReference<String> received = new AtomicReference<>();
        UiTextResolver resolver = UiTextResolver.withResolvers(
                (player, value) -> value.replace("%glyph%", ":custom_icon:"),
                (player, value) -> {
                    received.set(value);
                    return value.replace(":custom_icon:", "&b图标");
                }
        );

        String result = resolver.resolve(player(), "&7{state} %glyph%", Map.of("state", "RUNNING"));

        assertEquals("&7RUNNING :custom_icon:", received.get());
        assertEquals("§7RUNNING §b图标", result);
    }

    /** 没有资源包插件时保留各家标签，供之后安装插件或 CraftEngine 拦截器处理。 */
    @Test
    void preservesExternalGlyphTagsWhenProvidersAreUnavailable() {
        String template = ":custom_icon: <glyph:menu> <image:pack:menu> <shift:-8>";

        assertEquals(
                template,
                UiTextResolver.withoutPlayerPlaceholders().resolve(null, template, Map.of())
        );
    }

    /** 创建只用于提供非空玩家上下文的动态代理。 */
    private Player player() {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, arguments) -> null
        );
    }
}
