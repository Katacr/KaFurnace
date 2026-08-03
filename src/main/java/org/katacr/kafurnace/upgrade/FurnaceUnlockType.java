package org.katacr.kafurnace.upgrade;

import java.util.Locale;

/** 标识每座熔炉只需购买一次的三类永久能力。 */
public enum FurnaceUnlockType {
    OFFLINE_SMELTING,
    AUTO_OUTPUT_DELIVERY,
    COMPLETION_NOTIFICATION;

    /** 返回 upgrades.yml 和管理员命令共同使用的稳定键名。 */
    public String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 从管理员命令参数解析永久能力。 */
    public static FurnaceUnlockType parse(String value) {
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
