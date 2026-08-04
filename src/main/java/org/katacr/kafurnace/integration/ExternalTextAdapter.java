package org.katacr.kafurnace.integration;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/** 通过软依赖 API 将 ItemsAdder 与 Oraxen 字形标签转换为箱子标题可用的字符。 */
public final class ExternalTextAdapter {
    private static final String ITEMS_ADDER = "ItemsAdder";
    private static final String ORAXEN = "Oraxen";
    private static final String FONT_IMAGE_WRAPPER_CLASS =
            "dev.lone.itemsadder.api.FontImages.FontImageWrapper";
    private static final Pattern ORAXEN_GLYPH = Pattern.compile("<(?:glyph|g):", Pattern.CASE_INSENSITIVE);

    private static ClassLoader itemsAdderClassLoader;
    private static Method itemsAdderReplace;
    private static Method itemsAdderReplaceWithPlayer;

    private static ClassLoader oraxenClassLoader;
    private static Method miniMessageBuilder;
    private static Method miniMessageDeserialize;
    private static Method tagResolverStandard;
    private static Method tagResolverComposite;
    private static Method glyphResolverForPlayer;
    private static Field glyphResolver;
    private static Field shiftResolver;
    private static Method builderTags;
    private static Method builderBuild;
    private static Object legacySerializer;
    private static Method legacySerialize;
    private static Class<?> tagResolverClass;

    /** 禁止实例化纯静态标题字形适配器。 */
    private ExternalTextAdapter() {
    }

    /** 依次解析 ItemsAdder 和 Oraxen 标签；CraftEngine 标签保留给其数据包拦截器。 */
    public static String replace(Player player, String text) {
        String value = replaceItemsAdder(player, text);
        return replaceOraxen(player, value);
    }

    /** 使用 ItemsAdder FontImageWrapper 解析 :font_image: 与 :offset_N: 标签。 */
    private static String replaceItemsAdder(Player player, String text) {
        if (text.indexOf(':') < 0) {
            return text;
        }
        Plugin plugin = enabledPlugin(ITEMS_ADDER);
        if (plugin == null) {
            return text;
        }
        try {
            resolveItemsAdder(plugin.getClass().getClassLoader());
            Object result = player != null && itemsAdderReplaceWithPlayer != null
                    ? itemsAdderReplaceWithPlayer.invoke(null, player, text)
                    : itemsAdderReplace.invoke(null, text);
            return result instanceof String replaced ? replaced : text;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            return text;
        }
    }

    /** 查找并缓存 ItemsAdder 当前版本提供的字形替换方法。 */
    private static synchronized void resolveItemsAdder(ClassLoader loader) throws ReflectiveOperationException {
        if (itemsAdderClassLoader == loader) {
            return;
        }
        Class<?> wrapperClass = loader.loadClass(FONT_IMAGE_WRAPPER_CLASS);
        itemsAdderReplace = wrapperClass.getMethod("replaceFontImages", String.class);
        try {
            itemsAdderReplaceWithPlayer = wrapperClass.getMethod(
                    "replaceFontImages", Permissible.class, String.class
            );
        } catch (NoSuchMethodException exception) {
            itemsAdderReplaceWithPlayer = null;
        }
        itemsAdderClassLoader = loader;
    }

    /** 使用 Oraxen 的玩家 Glyph Resolver 和 Shift Resolver 解析 MiniMessage 字形标签。 */
    private static String replaceOraxen(Player player, String text) {
        if (!ORAXEN_GLYPH.matcher(text).find()) {
            return text;
        }
        Plugin plugin = enabledPlugin(ORAXEN);
        if (plugin == null) {
            return text;
        }
        try {
            resolveOraxen(plugin.getClass().getClassLoader());
            Object standard = tagResolverStandard.invoke(null);
            Object glyph = player == null
                    ? glyphResolver.get(null)
                    : glyphResolverForPlayer.invoke(null, player);
            Object shift = shiftResolver.get(null);
            Object resolvers = Array.newInstance(tagResolverClass, 3);
            Array.set(resolvers, 0, standard);
            Array.set(resolvers, 1, glyph);
            Array.set(resolvers, 2, shift);
            Object combined = tagResolverComposite.invoke(null, resolvers);
            Object builder = miniMessageBuilder.invoke(null);
            builderTags.invoke(builder, combined);
            Object miniMessage = builderBuild.invoke(builder);
            Object component = miniMessageDeserialize.invoke(miniMessage, text);
            Object result = legacySerialize.invoke(legacySerializer, component);
            return result instanceof String replaced ? replaced : text;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            return text;
        }
    }

    /** 查找并缓存 Oraxen 自带 Adventure 实例中的 Resolver、解析器与 Legacy 序列化器。 */
    private static synchronized void resolveOraxen(ClassLoader loader) throws ReflectiveOperationException {
        if (oraxenClassLoader == loader) {
            return;
        }
        Class<?> adventureUtils = loader.loadClass("io.th0rgal.oraxen.utils.AdventureUtils");
        Class<?> glyphTag = loader.loadClass("io.th0rgal.oraxen.glyphs.GlyphTag");
        Class<?> shiftTag = loader.loadClass("io.th0rgal.oraxen.glyphs.ShiftTag");
        Class<?> miniMessageClass = loader.loadClass("net.kyori.adventure.text.minimessage.MiniMessage");
        Class<?> componentClass = loader.loadClass("net.kyori.adventure.text.Component");
        Class<?> miniMessageBuilderClass = loader.loadClass(
                "net.kyori.adventure.text.minimessage.MiniMessage$Builder"
        );
        tagResolverClass = loader.loadClass("net.kyori.adventure.text.minimessage.tag.resolver.TagResolver");
        Class<?> resolverArrayClass = Array.newInstance(tagResolverClass, 0).getClass();

        miniMessageBuilder = miniMessageClass.getMethod("builder");
        miniMessageDeserialize = miniMessageClass.getMethod("deserialize", String.class);
        tagResolverStandard = tagResolverClass.getMethod("standard");
        tagResolverComposite = tagResolverClass.getMethod("resolver", resolverArrayClass);
        glyphResolverForPlayer = glyphTag.getMethod("getResolverForPlayer", Player.class);
        glyphResolver = glyphTag.getField("RESOLVER");
        shiftResolver = shiftTag.getField("RESOLVER");

        builderTags = miniMessageBuilderClass.getMethod("tags", tagResolverClass);
        builderBuild = miniMessageBuilderClass.getMethod("build");
        Field serializerField = adventureUtils.getField("LEGACY_SERIALIZER");
        legacySerializer = serializerField.get(null);
        legacySerialize = serializerField.getType().getMethod("serialize", componentClass);
        oraxenClassLoader = loader;
    }

    /** 返回当前已启用的软依赖实例；测试环境或插件缺失时返回 null。 */
    private static Plugin enabledPlugin(String name) {
        try {
            PluginManager manager = Bukkit.getPluginManager();
            Plugin plugin = manager == null ? null : manager.getPlugin(name);
            return plugin != null && plugin.isEnabled() ? plugin : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
