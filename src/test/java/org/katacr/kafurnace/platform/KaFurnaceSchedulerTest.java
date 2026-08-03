package org.katacr.kafurnace.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.lang.reflect.Proxy;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

/** 验证 Spigot 类路径不会提前解析 Folia 专用实现。 */
class KaFurnaceSchedulerTest {
    /** 验证缺少 RegionizedServer 时安全选择 Bukkit 调度分支。 */
    @Test
    void spigotClasspathDoesNotLoadFoliaAdapter() {
        Plugin plugin = (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, arguments) -> defaultValue(method.getReturnType())
        );

        assertFalse(new KaFurnaceScheduler(plugin).isFolia());
    }

    /** 为未使用的插件方法返回基本类型零值或 null。 */
    private Object defaultValue(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0F;
        }
        return 0.0D;
    }
}
