package org.katacr.kafurnace.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;

/** 在显式提供一次性 MySQL 测试库时验证真实建表、写入和读取。 */
class MySqlFurnaceRepositoryIntegrationTest {
    /** 写入一条随机快照、通过新查询读取，并只清理本次生成的记录。 */
    @Test
    void roundTripsSnapshotAgainstConfiguredMySql() throws Exception {
        String host = System.getenv("KAFURNACE_MYSQL_TEST_HOST");
        String database = System.getenv("KAFURNACE_MYSQL_TEST_DATABASE");
        Assumptions.assumeTrue(notBlank(host) && notBlank(database),
                "未配置一次性 MySQL 集成测试库");

        int port = Integer.parseInt(environment("KAFURNACE_MYSQL_TEST_PORT", "3306"));
        String username = environment("KAFURNACE_MYSQL_TEST_USERNAME", "kafurnace");
        String password = environment("KAFURNACE_MYSQL_TEST_PASSWORD", "");
        String parameters = environment(
                "KAFURNACE_MYSQL_TEST_PARAMS",
                "?sslMode=DISABLED&serverTimezone=UTC&connectTimeout=3000&socketTimeout=5000"
        );
        UUID furnaceId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        FurnaceData expected = emptyData(furnaceId, ownerId);
        MySqlFurnaceRepository repository = null;
        boolean saved = false;

        try {
            repository = new MySqlFurnaceRepository(
                    host, port, database, username, password, parameters,
                    Logger.getAnonymousLogger(), 8
            );
            repository.saveCritical(expected);
            saved = true;
            FurnaceData actual = repository.loadAll().stream()
                    .filter(data -> data.furnaceId().equals(furnaceId))
                    .findFirst()
                    .orElseThrow();

            assertEquals(expected, actual);
        } finally {
            if (repository != null) {
                repository.close();
            }
            if (saved) {
                deleteOwnRecord(host, port, database, username, password, parameters, furnaceId);
            }
        }
    }

    /** 创建不依赖 Bukkit 物品序列化的空熔炉数据。 */
    private FurnaceData emptyData(UUID furnaceId, UUID ownerId) {
        return new FurnaceData(
                furnaceId, ownerId, FurnaceState.IDLE,
                null, null, null, null, null,
                0L, 0L, 0L, 0L, 1_000L,
                0L, 0L, 1L, 1_000L, 0.0D, 0.0D,
                FurnaceType.FURNACE, 1, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }

    /** 使用与仓库相同的连接参数删除本测试生成的单条记录。 */
    private void deleteOwnRecord(
            String host,
            int port,
            String database,
            String username,
            String password,
            String parameters,
            UUID furnaceId
    ) throws Exception {
        String jdbcUrl = MySqlFurnaceRepository.buildJdbcUrl(host, port, database, parameters);
        try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM virtual_furnaces WHERE furnace_id = ?"
             )) {
            statement.setString(1, furnaceId.toString());
            statement.executeUpdate();
        }
    }

    /** 返回环境变量值；变量未设置时使用给定默认值。 */
    private String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }

    /** 判断集成测试必填环境变量是否具有非空内容。 */
    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
