package org.katacr.kafurnace.storage;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;

/** 统一 SQLite 与 MySQL 的完整熔炉快照参数顺序和反序列化规则。 */
final class JdbcFurnaceDataMapper {
    private JdbcFurnaceDataMapper() {
    }

    /** 按两个 JDBC 仓库共享的列顺序绑定一份不可变熔炉数据。 */
    static void bind(PreparedStatement statement, FurnaceData data) throws Exception {
        statement.setString(1, data.furnaceId().toString());
        statement.setString(2, data.ownerId().toString());
        statement.setString(3, data.state().name());
        statement.setBytes(4, ItemStackCodec.encode(data.input()));
        statement.setBytes(5, ItemStackCodec.encode(data.fuel()));
        statement.setBytes(6, ItemStackCodec.encode(data.output()));
        statement.setString(7, data.recipeKey());
        statement.setLong(8, data.cookProgressMillis());
        statement.setLong(9, data.cookDurationMillis());
        statement.setLong(10, data.burnRemainingMillis());
        statement.setLong(11, data.currentFuelDurationMillis());
        statement.setLong(12, data.lastAdvancedAt());
        statement.setLong(13, data.cycle());
        statement.setLong(14, data.settledCycle());
        statement.setLong(15, data.revision());
        statement.setLong(16, data.updatedAt());
        statement.setDouble(17, data.outputExperience());
        statement.setBytes(18, ItemStackCodec.encode(data.processingResult()));
        statement.setDouble(19, data.processingExperiencePerItem());
        statement.setString(20, data.type().name());
        statement.setInt(21, data.furnaceIndex());
        statement.setInt(22, data.upgrades().fuelEfficiencyLevel());
        statement.setInt(23, data.upgrades().smeltingSpeedLevel());
        statement.setInt(24, data.upgrades().inputSlotLevel());
        statement.setInt(25, data.upgrades().fuelSlotLevel());
        statement.setInt(26, data.upgrades().outputSlotLevel());
        statement.setBoolean(27, data.upgrades().offlineSmeltingEnabled());
        statement.setBoolean(28, data.upgrades().autoOutputDeliveryEnabled());
        statement.setBoolean(29, data.upgrades().completionNotificationEnabled());
        statement.setBytes(30, ItemStackCodec.encodeList(data.additionalInputs()));
        statement.setBytes(31, ItemStackCodec.encodeList(data.additionalFuels()));
        statement.setBytes(32, ItemStackCodec.encodeList(data.additionalOutputs()));
        statement.setBytes(33, DoubleListCodec.encode(data.additionalOutputExperiences()));
        statement.setInt(34, data.processingInputSlot());
        statement.setLong(35, data.completedBatchCycle());
        statement.setLong(36, data.notifiedBatchCycle());
    }

    /** 从共享表结构的一行恢复全部物品、计时、类型与升级字段。 */
    static FurnaceData read(ResultSet rows) throws Exception {
        return new FurnaceData(
                UUID.fromString(rows.getString("furnace_id")),
                UUID.fromString(rows.getString("owner_id")),
                FurnaceState.valueOf(rows.getString("state")),
                ItemStackCodec.decode(rows.getBytes("input_item")),
                ItemStackCodec.decode(rows.getBytes("fuel_item")),
                ItemStackCodec.decode(rows.getBytes("output_item")),
                ItemStackCodec.decode(rows.getBytes("processing_result")),
                rows.getString("recipe_key"),
                rows.getLong("cook_progress_ms"),
                rows.getLong("cook_duration_ms"),
                rows.getLong("burn_remaining_ms"),
                rows.getLong("fuel_duration_ms"),
                rows.getLong("last_advanced_at"),
                rows.getLong("cycle"),
                rows.getLong("settled_cycle"),
                rows.getLong("revision"),
                rows.getLong("updated_at"),
                rows.getDouble("processing_experience"),
                rows.getDouble("output_experience"),
                FurnaceType.valueOf(rows.getString("furnace_type")),
                rows.getInt("furnace_index"),
                new FurnaceUpgradeState(
                        rows.getInt("fuel_efficiency_level"),
                        rows.getInt("smelting_speed_level"),
                        rows.getInt("input_slot_level"),
                        rows.getInt("fuel_slot_level"),
                        rows.getInt("output_slot_level"),
                        rows.getBoolean("offline_smelting_enabled"),
                        rows.getBoolean("auto_output_delivery_enabled"),
                        rows.getBoolean("completion_notification_enabled")
                ),
                ItemStackCodec.decodeList(rows.getBytes("additional_input_items")),
                ItemStackCodec.decodeList(rows.getBytes("additional_fuel_items")),
                ItemStackCodec.decodeList(rows.getBytes("additional_output_items")),
                DoubleListCodec.decode(rows.getBytes("additional_output_experiences")),
                rows.getInt("processing_input_slot"),
                rows.getLong("completed_batch_cycle"),
                rows.getLong("notified_batch_cycle")
        );
    }
}
