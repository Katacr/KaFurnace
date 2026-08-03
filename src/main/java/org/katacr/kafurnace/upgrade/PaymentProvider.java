package org.katacr.kafurnace.upgrade;

import java.util.Locale;

/** 标识 upgrades.yml 中可用于购买熔炉与升级的经济提供者。 */
public enum PaymentProvider {
    VAULT,
    PLAYERPOINTS;

    /** 将配置值解析为受支持的提供者，未知值会阻止配置生效。 */
    public static PaymentProvider parse(String value, String path) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(path + " 缺少 provider");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(path + ".provider 包含未知提供者: " + value);
        }
    }

    /** 返回适合写入配置和界面变量的小写标识。 */
    public String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }
}
