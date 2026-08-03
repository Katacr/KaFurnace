package org.katacr.kafurnace.furnace;

/** 向绝对时间熔炼引擎提供可热重载的燃料效率和熔炼速度倍率。 */
public interface FurnaceUpgradeEffects {
    FurnaceUpgradeEffects NONE = new FurnaceUpgradeEffects() {
        /** 未配置升级系统时所有燃料使用原版时长。 */
        @Override
        public double fuelDurationMultiplier(int level) {
            return 1.0D;
        }

        /** 未配置升级系统时所有配方使用原版时长。 */
        @Override
        public double smeltingSpeedMultiplier(int level) {
            return 1.0D;
        }
    };

    /** 返回指定燃料效率等级对新点燃燃料的时长倍率。 */
    double fuelDurationMultiplier(int level);

    /** 返回指定熔炼速度等级对新开始轮次的速度倍率。 */
    double smeltingSpeedMultiplier(int level);
}
