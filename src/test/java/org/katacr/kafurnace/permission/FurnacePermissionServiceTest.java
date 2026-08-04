package org.katacr.kafurnace.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Set;
import org.bukkit.permissions.Permissible;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;

/** 验证四组玩家权限使用独立、稳定且管理员可绕过的边界。 */
class FurnacePermissionServiceTest {
    private final FurnacePermissionService permissions = new FurnacePermissionService();

    /** 数值权限应选择最高已授予节点，并在没有节点时保留系统上限。 */
    @Test
    void selectsHighestGrantedNumericLimit() {
        Permissible subject = subject(Set.of(
                "kafurnace.limit.furnaces.2",
                "kafurnace.limit.furnaces.4",
                "kafurnace.limit.upgrade.input_slot.3",
                "kafurnace.limit.upgrade.input_slot.5",
                "kafurnace.limit.upgrade.smelting_speed.2"
        ));

        assertEquals(4, permissions.maxFurnaces(subject));
        assertEquals(5, permissions.maxUpgradeLevel(subject, FurnaceUpgradeType.INPUT_SLOT));
        assertEquals(2, permissions.maxUpgradeLevel(subject, FurnaceUpgradeType.SMELTING_SPEED));
        assertEquals(6, permissions.maxUpgradeLevel(subject, FurnaceUpgradeType.FUEL_SLOT));
    }

    /** 解锁和炉型节点应彼此独立，不允许一个权限意外放开其他项目。 */
    @Test
    void checksUnlockAndTypePermissionsIndependently() {
        Permissible subject = subject(Set.of(
                "kafurnace.unlock.offline_smelting",
                "kafurnace.type.smoker"
        ));

        assertTrue(permissions.canUnlock(subject, FurnaceUnlockType.OFFLINE_SMELTING));
        assertFalse(permissions.canUnlock(subject, FurnaceUnlockType.AUTO_OUTPUT_DELIVERY));
        assertTrue(permissions.canSwitchType(subject, FurnaceType.SMOKER));
        assertFalse(permissions.canSwitchType(subject, FurnaceType.BLAST_FURNACE));
    }

    /** 管理员权限应绕过所有玩家限制。 */
    @Test
    void administratorBypassesPlayerLimits() {
        Permissible administrator = subject(Set.of("kafurnace.admin"));

        assertEquals(10, permissions.maxFurnaces(administrator));
        assertEquals(6, permissions.maxUpgradeLevel(administrator, FurnaceUpgradeType.OUTPUT_SLOT));
        assertTrue(permissions.canUnlock(administrator, FurnaceUnlockType.COMPLETION_NOTIFICATION));
        assertTrue(permissions.canSwitchType(administrator, FurnaceType.BLAST_FURNACE));
    }

    /** 创建只响应 hasPermission 的权限主体替身。 */
    private Permissible subject(Set<String> granted) {
        return (Permissible) Proxy.newProxyInstance(
                Permissible.class.getClassLoader(),
                new Class<?>[]{Permissible.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "hasPermission", "isPermissionSet" -> granted.contains((String) arguments[0]);
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> null;
                }
        );
    }
}
