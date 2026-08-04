package org.katacr.kafurnace.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

/** 验证普通 UI 按钮按配置顺序执行关闭和玩家命令动作。 */
class UiActionExecutorTest {
    /** 验证玩家命令兼容前导斜杠，并在 close 之后继续执行。 */
    @Test
    void executesCloseAndPlayerCommandInOrder() {
        List<String> executed = new ArrayList<>();
        Player player = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "closeInventory" -> {
                        executed.add("close");
                        yield null;
                    }
                    case "performCommand" -> {
                        executed.add("command:" + arguments[0]);
                        yield true;
                    }
                    default -> defaultValue(method.getReturnType());
                }
        );

        new UiActionExecutor(null).execute(player, List.of("close", "command: /main"));

        assertEquals(List.of("close", "command:main"), executed);
    }

    /** 为动态代理未使用的方法返回基本类型零值或 null。 */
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
