package org.katacr.kafurnace.upgrade;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.katacr.kafurnace.furnace.FurnaceType;

/** 保存一份经过完整校验、可由运行线程并发读取的升级配置快照。 */
public final class UpgradeSettings {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 6;

    private final Map<Integer, PaymentPrice> furnacePrices;
    private final Map<FurnaceType, PaymentPrice> typePrices;
    private final Map<FurnaceUnlockType, PaymentPrice> unlockPrices;
    private final Map<FurnaceUpgradeType, Map<Integer, UpgradeLevel>> upgradeLevels;

    /** 创建并深复制四类完整价格配置。 */
    public UpgradeSettings(
            Map<Integer, PaymentPrice> furnacePrices,
            Map<FurnaceType, PaymentPrice> typePrices,
            Map<FurnaceUnlockType, PaymentPrice> unlockPrices,
            Map<FurnaceUpgradeType, Map<Integer, UpgradeLevel>> upgradeLevels
    ) {
        this.furnacePrices = Collections.unmodifiableMap(new LinkedHashMap<>(furnacePrices));
        this.typePrices = Collections.unmodifiableMap(new EnumMap<>(typePrices));
        this.unlockPrices = Collections.unmodifiableMap(new EnumMap<>(unlockPrices));
        EnumMap<FurnaceUpgradeType, Map<Integer, UpgradeLevel>> copied =
                new EnumMap<>(FurnaceUpgradeType.class);
        upgradeLevels.forEach((type, levels) -> copied.put(
                type,
                Collections.unmodifiableMap(new LinkedHashMap<>(levels))
        ));
        this.upgradeLevels = Collections.unmodifiableMap(copied);
    }

    /** 返回购买指定序号熔炉的价格。 */
    public PaymentPrice furnacePrice(int furnaceIndex) {
        return require(furnacePrices.get(furnaceIndex), "未配置第 " + furnaceIndex + " 座熔炉价格");
    }

    /** 返回每次切换到目标设备类型时的价格。 */
    public PaymentPrice typePrice(FurnaceType type) {
        return require(typePrices.get(type), "未配置熔炉类型价格: " + type);
    }

    /** 返回指定永久能力的购买价格。 */
    public PaymentPrice unlockPrice(FurnaceUnlockType type) {
        return require(unlockPrices.get(type), "未配置解锁价格: " + type);
    }

    /** 返回升级到目标等级时的价格和倍率。 */
    public UpgradeLevel upgradeLevel(FurnaceUpgradeType type, int targetLevel) {
        Map<Integer, UpgradeLevel> levels = upgradeLevels.get(type);
        return require(levels == null ? null : levels.get(targetLevel),
                "未配置 " + type + " 的目标等级 " + targetLevel);
    }

    /** 返回某级燃料效率倍率；一级固定为 1.0。 */
    public double fuelDurationMultiplier(int level) {
        return level <= MIN_LEVEL
                ? 1.0D
                : upgradeLevel(FurnaceUpgradeType.FUEL_EFFICIENCY, level).effectMultiplier();
    }

    /** 返回某级熔炼速度倍率；一级固定为 1.0。 */
    public double smeltingSpeedMultiplier(int level) {
        return level <= MIN_LEVEL
                ? 1.0D
                : upgradeLevel(FurnaceUpgradeType.SMELTING_SPEED, level).effectMultiplier();
    }

    /** 对理论上已校验存在的值提供明确失败信息。 */
    private static <T> T require(T value, String message) {
        if (value == null) {
            throw new IllegalStateException(message);
        }
        return value;
    }

    /** 保存升级到一个目标等级所需价格及该等级运行倍率。 */
    public record UpgradeLevel(PaymentPrice price, double effectMultiplier) {
        /** 拒绝缺失价格和非正倍率。 */
        public UpgradeLevel {
            Objects.requireNonNull(price, "price");
            if (!Double.isFinite(effectMultiplier) || effectMultiplier <= 0.0D) {
                throw new IllegalArgumentException("effectMultiplier must be finite and positive");
            }
        }
    }
}
