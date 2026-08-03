package org.katacr.kafurnace.furnace;

/** 保存一座虚拟熔炉的持久化等级与永久能力开关。 */
public record FurnaceUpgradeState(
        int fuelEfficiencyLevel,
        int smeltingSpeedLevel,
        int inputSlotLevel,
        int fuelSlotLevel,
        int outputSlotLevel,
        boolean offlineSmeltingEnabled,
        boolean autoOutputDeliveryEnabled,
        boolean completionNotificationEnabled
) {
    public static final int INITIAL_LEVEL = 1;
    public static final int MAX_LEVEL = 6;

    /** 校验所有等级位于发布支持的一到六级，避免损坏数据进入运行状态。 */
    public FurnaceUpgradeState {
        requireLevel(fuelEfficiencyLevel, "fuelEfficiencyLevel");
        requireLevel(smeltingSpeedLevel, "smeltingSpeedLevel");
        requireLevel(inputSlotLevel, "inputSlotLevel");
        requireLevel(fuelSlotLevel, "fuelSlotLevel");
        requireLevel(outputSlotLevel, "outputSlotLevel");
    }

    /** 返回新熔炉和持久化默认值共同使用的首版升级状态。 */
    public static FurnaceUpgradeState initial() {
        return new FurnaceUpgradeState(
                INITIAL_LEVEL,
                INITIAL_LEVEL,
                INITIAL_LEVEL,
                INITIAL_LEVEL,
                INITIAL_LEVEL,
                false,
                false,
                false
        );
    }

    /** 返回替换一类逐级属性后的不可变状态。 */
    public FurnaceUpgradeState withLevel(org.katacr.kafurnace.upgrade.FurnaceUpgradeType type, int level) {
        return switch (type) {
            case INPUT_SLOT -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, level, fuelSlotLevel, outputSlotLevel,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
            case FUEL_SLOT -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, inputSlotLevel, level, outputSlotLevel,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
            case OUTPUT_SLOT -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, inputSlotLevel, fuelSlotLevel, level,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
            case FUEL_EFFICIENCY -> new FurnaceUpgradeState(
                    level, smeltingSpeedLevel, inputSlotLevel, fuelSlotLevel, outputSlotLevel,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
            case SMELTING_SPEED -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, level, inputSlotLevel, fuelSlotLevel, outputSlotLevel,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
        };
    }

    /** 返回替换一类永久能力后的不可变状态。 */
    public FurnaceUpgradeState withUnlock(org.katacr.kafurnace.upgrade.FurnaceUnlockType type, boolean enabled) {
        return switch (type) {
            case OFFLINE_SMELTING -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, inputSlotLevel, fuelSlotLevel, outputSlotLevel,
                    enabled, autoOutputDeliveryEnabled, completionNotificationEnabled
            );
            case AUTO_OUTPUT_DELIVERY -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, inputSlotLevel, fuelSlotLevel, outputSlotLevel,
                    offlineSmeltingEnabled, enabled, completionNotificationEnabled
            );
            case COMPLETION_NOTIFICATION -> new FurnaceUpgradeState(
                    fuelEfficiencyLevel, smeltingSpeedLevel, inputSlotLevel, fuelSlotLevel, outputSlotLevel,
                    offlineSmeltingEnabled, autoOutputDeliveryEnabled, enabled
            );
        };
    }

    /** 返回指定逐级属性的当前等级。 */
    public int level(org.katacr.kafurnace.upgrade.FurnaceUpgradeType type) {
        return switch (type) {
            case INPUT_SLOT -> inputSlotLevel;
            case FUEL_SLOT -> fuelSlotLevel;
            case OUTPUT_SLOT -> outputSlotLevel;
            case FUEL_EFFICIENCY -> fuelEfficiencyLevel;
            case SMELTING_SPEED -> smeltingSpeedLevel;
        };
    }

    /** 返回指定永久能力是否已经解锁。 */
    public boolean unlocked(org.katacr.kafurnace.upgrade.FurnaceUnlockType type) {
        return switch (type) {
            case OFFLINE_SMELTING -> offlineSmeltingEnabled;
            case AUTO_OUTPUT_DELIVERY -> autoOutputDeliveryEnabled;
            case COMPLETION_NOTIFICATION -> completionNotificationEnabled;
        };
    }

    /** 拒绝超出一到六级的状态。 */
    private static void requireLevel(int value, String name) {
        if (value < INITIAL_LEVEL || value > MAX_LEVEL) {
            throw new IllegalArgumentException(name + " must be between 1 and " + MAX_LEVEL);
        }
    }
}
