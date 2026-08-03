package org.katacr.kafurnace.test;

import java.lang.reflect.Proxy;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.UnsafeValues;
import org.bukkit.inventory.ItemFactory;

/** 为纯 JUnit 基础物品测试安装最小 Bukkit Server 与 ItemFactory 代理。 */
public final class BukkitTestBootstrap {
    /** 禁止实例化纯静态测试引导器。 */
    private BukkitTestBootstrap() {
    }

    /** 安装一次只支持基础 ItemStack 相似性判断的测试服务器代理。 */
    public static synchronized void install() {
        if (Bukkit.getServer() != null) {
            return;
        }
        ItemFactory itemFactory = (ItemFactory) Proxy.newProxyInstance(
                ItemFactory.class.getClassLoader(),
                new Class<?>[] {ItemFactory.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("equals") && args != null && args.length == 2) {
                        return Objects.equals(args[0], args[1]);
                    }
                    return defaultValue(method.getReturnType());
                }
        );
        UnsafeValues unsafeValues = (UnsafeValues) Proxy.newProxyInstance(
                UnsafeValues.class.getClassLoader(),
                new Class<?>[] {UnsafeValues.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataVersion" -> 2_586;
                    case "getMaterial" -> Material.matchMaterial((String) args[0]);
                    default -> defaultValue(method.getReturnType());
                }
        );
        Server server = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(),
                new Class<?>[] {Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getItemFactory" -> itemFactory;
                    case "getUnsafe" -> unsafeValues;
                    case "getLogger" -> Logger.getLogger("KaFurnace-Test");
                    case "getName" -> "KaFurnace-Test";
                    case "getVersion", "getBukkitVersion" -> "1.16.5-test";
                    default -> defaultValue(method.getReturnType());
                }
        );
        Bukkit.setServer(server);
    }

    /** 返回代理方法所需的 Java 基本类型默认值。 */
    private static Object defaultValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == char.class) {
            return '\0';
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0F;
        }
        return 0.0D;
    }
}
