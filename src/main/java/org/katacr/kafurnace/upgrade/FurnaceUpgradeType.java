package org.katacr.kafurnace.upgrade;

import java.util.Locale;

/** 标识每座熔炉可逐级购买的五类等级属性。 */
public enum FurnaceUpgradeType {
    INPUT_SLOT,
    FUEL_SLOT,
    OUTPUT_SLOT,
    FUEL_EFFICIENCY,
    SMELTING_SPEED;

    /** 返回 upgrades.yml 和管理员命令共同使用的稳定键名。 */
    public String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 从管理员命令参数解析升级属性。 */
    public static FurnaceUpgradeType parse(String value) {
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
