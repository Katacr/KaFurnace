package org.katacr.kafurnace.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 验证 MySQL 首版连接地址校验和快照 UPSERT 参数契约。 */
class MySqlFurnaceRepositoryTest {
    /** 验证带问号和不带问号的用户参数都生成同一合法 JDBC 地址。 */
    @Test
    void buildsNormalizedJdbcUrl() {
        assertEquals(
                "jdbc:mysql://db.example.test:3307/kafurnace?useSSL=true",
                MySqlFurnaceRepository.buildJdbcUrl(
                        "db.example.test", 3307, "kafurnace", "useSSL=true"
                )
        );
        assertEquals(
                "jdbc:mysql://localhost:3306/kafurnace?serverTimezone=UTC",
                MySqlFurnaceRepository.buildJdbcUrl(
                        "localhost", 3306, "kafurnace", "?serverTimezone=UTC"
                )
        );
    }

    /** 验证无效端口和可改变 JDBC 路径语义的数据库名会被拒绝。 */
    @Test
    void rejectsInvalidConnectionCoordinates() {
        assertThrows(IllegalArgumentException.class, () ->
                MySqlFurnaceRepository.buildJdbcUrl("localhost", 0, "kafurnace", "")
        );
        assertThrows(IllegalArgumentException.class, () ->
                MySqlFurnaceRepository.buildJdbcUrl("localhost", 3306, "name?other=true", "")
        );
    }

    /** 验证 MySQL 写入包含完整 37 列，并使用主键冲突更新。 */
    @Test
    void declaresCompleteUpsertContract() {
        long parameterCount = MySqlFurnaceRepository.UPSERT.chars().filter(value -> value == '?').count();

        assertEquals(36L, parameterCount);
        assertTrue(MySqlFurnaceRepository.UPSERT.contains("ON DUPLICATE KEY UPDATE"));
        assertTrue(MySqlFurnaceRepository.UPSERT.contains("offline_smelting_enabled"));
        assertTrue(MySqlFurnaceRepository.UPSERT.contains("auto_output_delivery_enabled"));
        assertTrue(MySqlFurnaceRepository.UPSERT.contains("additional_input_items"));
    }
}
