package org.katacr.kafurnace.permission;

import org.bukkit.permissions.Permissible;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.UpgradeSettings;

/** 集中解析玩家熔炉数量、升级等级、能力解锁和炉型切换权限。 */
public final class FurnacePermissionService {
    private static final String ADMIN_PERMISSION = "kafurnace.admin";

    /** 返回玩家允许拥有的最大熔炉数量；管理员和无权限上下文使用系统上限。 */
    public int maxFurnaces(Permissible subject) {
        if (subject == null || subject.hasPermission(ADMIN_PERMISSION)) {
            return FurnaceService.ABSOLUTE_MAX_FURNACES;
        }
        return highestGranted(
                subject,
                "kafurnace.limit.furnaces.",
                1,
                FurnaceService.ABSOLUTE_MAX_FURNACES,
                FurnaceService.ABSOLUTE_MAX_FURNACES
        );
    }

    /** 返回玩家对指定属性允许达到的最高等级。 */
    public int maxUpgradeLevel(Permissible subject, FurnaceUpgradeType type) {
        if (subject == null || subject.hasPermission(ADMIN_PERMISSION)) {
            return UpgradeSettings.MAX_LEVEL;
        }
        return highestGranted(
                subject,
                "kafurnace.limit.upgrade." + type.configKey() + ".",
                UpgradeSettings.MIN_LEVEL,
                UpgradeSettings.MAX_LEVEL,
                UpgradeSettings.MAX_LEVEL
        );
    }

    /** 判断玩家是否允许购买指定永久能力。 */
    public boolean canUnlock(Permissible subject, FurnaceUnlockType type) {
        return allowed(subject, "kafurnace.unlock." + type.configKey());
    }

    /** 判断玩家是否允许把设备切换为指定炉型。 */
    public boolean canSwitchType(Permissible subject, FurnaceType type) {
        return allowed(subject, "kafurnace.type." + type.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** 无权限上下文用于领域测试并保留原行为；在线玩家按节点或管理员权限判断。 */
    private boolean allowed(Permissible subject, String permission) {
        return subject == null
                || subject.hasPermission(ADMIN_PERMISSION)
                || subject.hasPermission(permission);
    }

    /** 从高到低选择已授予的数值节点，没有任何节点时保留默认系统上限。 */
    private int highestGranted(
            Permissible subject,
            String prefix,
            int minimum,
            int maximum,
            int fallback
    ) {
        for (int value = maximum; value >= minimum; value--) {
            if (subject.hasPermission(prefix + value)) {
                return value;
            }
        }
        return fallback;
    }
}
