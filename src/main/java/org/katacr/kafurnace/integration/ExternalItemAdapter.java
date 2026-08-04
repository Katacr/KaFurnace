package org.katacr.kafurnace.integration;

import java.lang.reflect.Method;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/** 通过反射创建 ItemsAdder、Oraxen 和 CraftEngine 自定义物品，并保持三者为软依赖。 */
public final class ExternalItemAdapter {
    private static final Provider ITEMS_ADDER = new ItemsAdderProvider();
    private static final Provider ORAXEN = new OraxenProvider();
    private static final Provider CRAFT_ENGINE = new CraftEngineProvider();

    /** 禁止实例化纯静态外部物品适配器。 */
    private ExternalItemAdapter() {
    }

    /** 规范化受支持的外部物品 ID；非外部格式或缺少实际 ID 时返回 null。 */
    public static String normalizeId(String rawId) {
        ParsedId parsed = parseId(rawId);
        return parsed == null ? null : parsed.provider().prefix() + ":" + parsed.value();
    }

    /** 根据带提供方前缀的 ID 创建自定义物品；插件或物品不可用时返回 null。 */
    public static ItemStack create(String rawId, Player player) {
        ParsedId parsed = parseId(rawId);
        if (parsed == null) {
            return null;
        }
        ItemStack item = parsed.provider().create(parsed.value(), player);
        return item == null ? null : item.clone();
    }

    /** 把完整配置 ID 拆分为提供方和插件原生 ID。 */
    private static ParsedId parseId(String rawId) {
        if (rawId == null) {
            return null;
        }
        String trimmed = rawId.trim();
        int separator = trimmed.indexOf(':');
        if (separator <= 0 || separator == trimmed.length() - 1) {
            return null;
        }
        Provider provider = switch (trimmed.substring(0, separator).toLowerCase(Locale.ROOT)) {
            case "itemsadder", "ia" -> ITEMS_ADDER;
            case "oraxen" -> ORAXEN;
            case "craftengine", "ce" -> CRAFT_ENGINE;
            default -> null;
        };
        if (provider == null) {
            return null;
        }
        String value = trimmed.substring(separator + 1).trim();
        return value.isEmpty() ? null : new ParsedId(provider, value);
    }

    /** 返回当前已启用的软依赖实例，避免在禁用阶段调用外部 API。 */
    private static Plugin enabledPlugin(String name) {
        try {
            PluginManager manager = Bukkit.getPluginManager();
            Plugin plugin = manager == null ? null : manager.getPlugin(name);
            return plugin != null && plugin.isEnabled() ? plugin : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** 将外部插件 API 或类加载错误降级为无法创建，避免中断菜单打开。 */
    private static ItemStack invokeSafely(ItemSupplier supplier) {
        try {
            return supplier.get();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            return null;
        }
    }

    /** 保存已识别的提供方及其插件原生物品 ID。 */
    private record ParsedId(Provider provider, String value) {
    }

    /** 定义一个可选自定义物品插件所需的最小创建能力。 */
    private interface Provider {
        String prefix();

        ItemStack create(String id, Player player);
    }

    /** 允许反射创建过程抛出受检异常的内部函数。 */
    @FunctionalInterface
    private interface ItemSupplier {
        ItemStack get() throws ReflectiveOperationException;
    }

    /** 使用 ItemsAdder CustomStack API 创建自定义物品。 */
    private static final class ItemsAdderProvider implements Provider {
        private static final String PLUGIN_NAME = "ItemsAdder";
        private static final String CUSTOM_STACK_CLASS = "dev.lone.itemsadder.api.CustomStack";

        private ClassLoader classLoader;
        private Method byIdMethod;
        private Method itemStackMethod;

        @Override
        public String prefix() {
            return "itemsadder";
        }

        @Override
        public ItemStack create(String id, Player player) {
            return invokeSafely(() -> {
                Plugin plugin = enabledPlugin(PLUGIN_NAME);
                if (plugin == null) {
                    return null;
                }
                resolve(plugin);
                Object customStack = byIdMethod.invoke(null, id);
                return customStack == null ? null : (ItemStack) itemStackMethod.invoke(customStack);
            });
        }

        /** 查找并缓存当前 ItemsAdder 类加载器中的 CustomStack 创建方法。 */
        private synchronized void resolve(Plugin plugin) throws ReflectiveOperationException {
            ClassLoader loader = plugin.getClass().getClassLoader();
            if (classLoader == loader) {
                return;
            }
            Class<?> customStackClass = loader.loadClass(CUSTOM_STACK_CLASS);
            byIdMethod = customStackClass.getMethod("getInstance", String.class);
            itemStackMethod = customStackClass.getMethod("getItemStack");
            classLoader = loader;
        }
    }

    /** 使用 OraxenItems API 创建自定义物品。 */
    private static final class OraxenProvider implements Provider {
        private static final String PLUGIN_NAME = "Oraxen";
        private static final String ORAXEN_ITEMS_CLASS = "io.th0rgal.oraxen.api.OraxenItems";

        private ClassLoader classLoader;
        private Method byIdMethod;
        private Method buildMethod;

        @Override
        public String prefix() {
            return "oraxen";
        }

        @Override
        public ItemStack create(String id, Player player) {
            return invokeSafely(() -> {
                Plugin plugin = enabledPlugin(PLUGIN_NAME);
                if (plugin == null) {
                    return null;
                }
                resolve(plugin);
                Object builder = byIdMethod.invoke(null, id);
                return builder == null ? null : (ItemStack) buildMethod.invoke(builder);
            });
        }

        /** 查找并缓存当前 Oraxen 类加载器中的物品构建方法。 */
        private synchronized void resolve(Plugin plugin) throws ReflectiveOperationException {
            ClassLoader loader = plugin.getClass().getClassLoader();
            if (classLoader == loader) {
                return;
            }
            Class<?> itemsClass = loader.loadClass(ORAXEN_ITEMS_CLASS);
            byIdMethod = itemsClass.getMethod("getItemById", String.class);
            buildMethod = byIdMethod.getReturnType().getMethod("build");
            classLoader = loader;
        }
    }

    /** 使用 CraftEngineItems API 创建可带玩家上下文的自定义物品。 */
    private static final class CraftEngineProvider implements Provider {
        private static final String PLUGIN_NAME = "CraftEngine";
        private static final String CRAFT_ENGINE_ITEMS_CLASS =
                "net.momirealms.craftengine.bukkit.api.CraftEngineItems";

        private ClassLoader classLoader;
        private Method byIdMethod;
        private Method buildWithPlayerMethod;
        private Method buildMethod;

        @Override
        public String prefix() {
            return "craftengine";
        }

        @Override
        public ItemStack create(String id, Player player) {
            return invokeSafely(() -> {
                Plugin plugin = enabledPlugin(PLUGIN_NAME);
                if (plugin == null) {
                    return null;
                }
                resolve(plugin);
                Object definition = byIdMethod.invoke(null, id);
                if (definition == null) {
                    return null;
                }
                Object item = player != null && buildWithPlayerMethod != null
                        ? buildWithPlayerMethod.invoke(definition, player)
                        : buildMethod.invoke(definition);
                return (ItemStack) item;
            });
        }

        /** 查找并缓存当前 CraftEngine 类加载器中的物品定义构建方法。 */
        private synchronized void resolve(Plugin plugin) throws ReflectiveOperationException {
            ClassLoader loader = plugin.getClass().getClassLoader();
            if (classLoader == loader) {
                return;
            }
            Class<?> itemsClass = loader.loadClass(CRAFT_ENGINE_ITEMS_CLASS);
            byIdMethod = itemsClass.getMethod("byId", String.class);
            Class<?> definitionClass = byIdMethod.getReturnType();
            buildWithPlayerMethod = definitionClass.getMethod("buildBukkitItem", Player.class);
            buildMethod = definitionClass.getMethod("buildBukkitItem");
            classLoader = loader;
        }
    }
}
