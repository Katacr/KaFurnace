package org.katacr.kafurnace.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;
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
                "minecraft:iron_ingot", 250L, 1_000L,
                5_000L, 10_000L, 123_456L,
                4L, 4L, 9L, 123_456L, 1.25D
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
        assertEquals(expected.recipeKey(), actual.recipeKey());
        assertEquals(expected.cookProgressMillis(), actual.cookProgressMillis());
        assertEquals(expected.burnRemainingMillis(), actual.burnRemainingMillis());
        assertEquals(expected.outputExperience(), actual.outputExperience(), 0.000_001D);
    }
}
