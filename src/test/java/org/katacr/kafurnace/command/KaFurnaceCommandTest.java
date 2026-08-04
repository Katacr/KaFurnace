package org.katacr.kafurnace.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.i18n.MessageService;

/** 验证帮助输出和 Tab 补全按管理权限隔离。 */
class KaFurnaceCommandTest {
    /** 验证普通用户只看到公开帮助，管理员同时看到管理命令。 */
    @Test
    void helpOutputIsFilteredByPermission() {
        KaFurnaceCommand command = new KaFurnaceCommand(null, null, new MessageService(null));
        List<String> userMessages = new ArrayList<>();
        List<String> adminMessages = new ArrayList<>();

        command.onCommand(sender(false, userMessages), null, "kf", new String[]{"help"});
        command.onCommand(sender(true, adminMessages), null, "kf", new String[]{"help"});

        assertEquals(List.of(
                "command.help.header",
                "command.help.open",
                "command.help.open-index",
                "command.help.lang-view"
        ), userMessages);
        assertEquals(List.of(
                "command.help.header",
                "command.help.open",
                "command.help.open-index",
                "command.help.lang-view",
                "command.help.reload",
                "command.help.lang-set",
                "command.help.ui",
                "command.help.admin-open",
                "command.help.admin"
        ), adminMessages);
    }

    /** 验证公开和管理子命令及语言参数的前缀补全。 */
    @Test
    void tabCompletionIncludesOnlyAuthorizedValues() {
        KaFurnaceCommand command = new KaFurnaceCommand(null, null, null);

        assertEquals(
                List.of("help", "lang", "open"),
                command.onTabComplete(sender(false, new ArrayList<>()), null, "kf", new String[]{""})
        );
        assertEquals(
                List.of("reload"),
                command.onTabComplete(sender(true, new ArrayList<>()), null, "kf", new String[]{"re"})
        );
        assertEquals(
                List.of("zh_CN"),
                command.onTabComplete(sender(true, new ArrayList<>()), null, "kf", new String[]{"lang", "zh"})
        );
        assertEquals(
                List.of(),
                command.onTabComplete(sender(false, new ArrayList<>()), null, "kf", new String[]{"ui", ""})
        );
        assertEquals(
                List.of("1", "10"),
                command.onTabComplete(sender(false, new ArrayList<>()), null, "kf", new String[]{"open", "1"})
        );
        assertEquals(
                List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10"),
                command.onTabComplete(
                        sender(true, new ArrayList<>()), null, "kf", new String[]{"admin", "target", ""}
                )
        );
        assertEquals(
                List.of("open"),
                command.onTabComplete(
                        sender(true, new ArrayList<>()), null, "kf",
                        new String[]{"admin", "target", "1", ""}
                )
        );
    }

    /** 创建可配置管理权限并记录单行消息的命令发送者替身。 */
    private CommandSender sender(boolean admin, List<String> messages) {
        return (CommandSender) Proxy.newProxyInstance(
                CommandSender.class.getClassLoader(),
                new Class<?>[]{CommandSender.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "hasPermission", "isPermissionSet" -> admin;
                    case "sendMessage" -> {
                        if (arguments != null && arguments.length > 0 && arguments[0] instanceof String message) {
                            messages.add(message);
                        }
                        yield null;
                    }
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> admin ? "AdminSender" : "UserSender";
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    /** 为未使用的命令发送者方法返回基本类型零值或 null。 */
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
