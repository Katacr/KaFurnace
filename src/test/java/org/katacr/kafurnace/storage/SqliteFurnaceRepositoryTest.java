package org.katacr.kafurnace.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证 SQLite 完整快照经过关闭和重开后的持久化结果。 */
class SqliteFurnaceRepositoryTest {
    /** 初始化 Bukkit 物品序列化所需的最小测试环境。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 写入带三种虚拟物品的快照并从新连接完整读取。 */
    @Test
    void roundTripsCompleteSnapshot(@TempDir Path directory) {
        Path database = directory.resolve("furnaces.db");
        UUID furnaceId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        FurnaceData expected = new FurnaceData(
                furnaceId, ownerId, FurnaceState.RUNNING,
                new ItemStack(Material.IRON_ORE, 3),
                new ItemStack(Material.COAL, 2),
                new ItemStack(Material.IRON_INGOT, 4),
                new ItemStack(Material.IRON_INGOT),
                "minecraft:iron_ingot", 250L, 1_000L,
                5_000L, 10_000L, 123_456L,
                4L, 4L, 9L, 123_456L, 0.7D, 1.25D,
                FurnaceType.BLAST_FURNACE, 3,
                new FurnaceUpgradeState(2, 3, 4, 5, 6, true, true, true),
                List.of(new ItemStack(Material.GOLD_ORE, 2)),
                List.of(new ItemStack(Material.CHARCOAL, 3)),
                List.of(new ItemStack(Material.GOLD_INGOT, 4)),
                List.of(2.5D),
                1, 8L, 7L
        );

        SqliteFurnaceRepository writer = new SqliteFurnaceRepository(database, Logger.getAnonymousLogger());
        writer.flush(List.of(expected));
        writer.close();

        SqliteFurnaceRepository reader = new SqliteFurnaceRepository(database, Logger.getAnonymousLogger());
        FurnaceData actual = reader.loadAll().get(0);
        reader.close();

        assertEquals(furnaceId, actual.furnaceId());
        assertEquals(ownerId, actual.ownerId());
        assertEquals(expected.state(), actual.state());
        assertEquals(expected.input(), actual.input());
        assertEquals(expected.fuel(), actual.fuel());
        assertEquals(expected.output(), actual.output());
        assertEquals(expected.processingResult(), actual.processingResult());
        assertEquals(expected.recipeKey(), actual.recipeKey());
        assertEquals(expected.cookProgressMillis(), actual.cookProgressMillis());
        assertEquals(expected.burnRemainingMillis(), actual.burnRemainingMillis());
        assertEquals(expected.processingExperiencePerItem(), actual.processingExperiencePerItem(), 0.000_001D);
        assertEquals(expected.outputExperience(), actual.outputExperience(), 0.000_001D);
        assertEquals(expected.type(), actual.type());
        assertEquals(expected.furnaceIndex(), actual.furnaceIndex());
        assertEquals(expected.upgrades(), actual.upgrades());
        assertEquals(expected.additionalInputs(), actual.additionalInputs());
        assertEquals(expected.additionalFuels(), actual.additionalFuels());
        assertEquals(expected.additionalOutputs(), actual.additionalOutputs());
        assertEquals(expected.additionalOutputExperiences(), actual.additionalOutputExperiences());
        assertEquals(expected.processingInputSlot(), actual.processingInputSlot());
        assertEquals(expected.completedBatchCycle(), actual.completedBatchCycle());
        assertEquals(expected.notifiedBatchCycle(), actual.notifiedBatchCycle());
    }

    /** 验证全新数据库一次创建当前发布所需的物品、类型和升级字段。 */
    @Test
    void createsCurrentSchema(@TempDir Path directory) throws Exception {
        Path database = directory.resolve("fresh.db");
        SqliteFurnaceRepository repository = new SqliteFurnaceRepository(database, Logger.getAnonymousLogger());
        repository.close();

        assertTrue(columns(database).containsAll(Set.of(
                "processing_result", "processing_experience",
                "furnace_type", "furnace_index", "fuel_efficiency_level", "smelting_speed_level",
                "input_slot_level", "fuel_slot_level", "output_slot_level",
                "offline_smelting_enabled", "auto_output_delivery_enabled",
                "completion_notification_enabled", "additional_input_items",
                "additional_fuel_items", "additional_output_items", "processing_input_slot",
                "additional_output_experiences", "completed_batch_cycle", "notified_batch_cycle"
        )));
    }

    /** 验证同一所有者的两座熔炉可独立写入并按序号恢复。 */
    @Test
    void persistsMultipleFurnacesForSameOwner(@TempDir Path directory) {
        Path database = directory.resolve("multiple.db");
        UUID ownerId = UUID.randomUUID();
        FurnaceData first = data(ownerId, 1, FurnaceType.FURNACE);
        FurnaceData second = data(ownerId, 2, FurnaceType.SMOKER);

        SqliteFurnaceRepository writer = new SqliteFurnaceRepository(database, Logger.getAnonymousLogger());
        writer.flush(List.of(first, second));
        writer.close();

        SqliteFurnaceRepository reader = new SqliteFurnaceRepository(database, Logger.getAnonymousLogger());
        List<FurnaceData> loaded = reader.loadAll();
        reader.close();

        assertEquals(2, loaded.size());
        assertEquals(1, loaded.get(0).furnaceIndex());
        assertEquals(FurnaceType.SMOKER, loaded.get(1).type());
    }

    /** 创建指定所有者、序号和类型的空快照数据。 */
    private FurnaceData data(UUID ownerId, int index, FurnaceType type) {
        return new FurnaceData(
                UUID.randomUUID(), ownerId, FurnaceState.IDLE,
                null, null, null, null, null,
                0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0.0D, 0.0D,
                type, index, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }

    /** 返回数据库当前虚拟熔炉表的字段名集合。 */
    private Set<String> columns(Path database) throws Exception {
        Set<String> names = new HashSet<>();
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("PRAGMA table_info(virtual_furnaces)")) {
            while (rows.next()) {
                names.add(rows.getString("name"));
            }
        }
        return names;
    }
}
