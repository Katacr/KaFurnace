package org.katacr.kafurnace.test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.UnsafeValues;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;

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
                    case "createInventory" -> createInventory(args);
                    case "getLogger" -> Logger.getLogger("KaFurnace-Test");
                    case "getName" -> "KaFurnace-Test";
                    case "getVersion", "getBukkitVersion" -> "1.16.5-test";
                    default -> defaultValue(method.getReturnType());
                }
        );
        Bukkit.setServer(server);
    }

    /** 为控制器测试创建支持 holder、容量和物品读写的内存库存。 */
    private static Inventory createInventory(Object[] arguments) {
        InventoryHolder holder = (InventoryHolder) arguments[0];
        int size = arguments[1] instanceof Integer configuredSize
                ? configuredSize
                : ((InventoryType) arguments[1]).getDefaultSize();
        ItemStack[] contents = new ItemStack[size];
        return (Inventory) Proxy.newProxyInstance(
                Inventory.class.getClassLoader(),
                new Class<?>[] {Inventory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getHolder" -> holder;
                    case "getSize" -> size;
                    case "getItem" -> contents[(int) args[0]];
                    case "setItem" -> {
                        contents[(int) args[0]] = args[1] == null ? null : ((ItemStack) args[1]).clone();
                        yield null;
                    }
                    case "getContents", "getStorageContents" -> contents.clone();
                    case "clear" -> {
                        if (args == null || args.length == 0) {
                            Arrays.fill(contents, null);
                        } else {
                            contents[(int) args[0]] = null;
                        }
                        yield null;
                    }
                    case "firstEmpty" -> firstEmpty(contents);
                    case "iterator" -> Arrays.asList(contents).listIterator();
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "KaFurnaceTestInventory[size=" + size + "]";
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    /** 返回内存库存中的第一个空槽。 */
    private static int firstEmpty(ItemStack[] contents) {
        for (int index = 0; index < contents.length; index++) {
            if (contents[index] == null || contents[index].getType().isAir()) {
                return index;
            }
        }
        return -1;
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
