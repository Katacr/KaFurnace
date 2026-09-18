package org.katacr.kafurnace.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.katacr.kafurnace.furnace.FurnaceData;

/** 使用单写线程和 SQLite 原子 UPSERT 持久化虚拟熔炉完整快照。 */
public final class SqliteFurnaceRepository implements FurnaceRepository {
    private static final String UPSERT = """
            INSERT INTO virtual_furnaces (
              furnace_id, owner_id, state, input_item, fuel_item, output_item,
              recipe_key, cook_progress_ms, cook_duration_ms, burn_remaining_ms,
              fuel_duration_ms, last_advanced_at, cycle, settled_cycle,
              revision, updated_at, output_experience, processing_result,
              processing_experience, furnace_type, furnace_index,
              fuel_efficiency_level, smelting_speed_level, input_slot_level, fuel_slot_level,
              output_slot_level, offline_smelting_enabled, auto_output_delivery_enabled,
              completion_notification_enabled, additional_input_items, additional_fuel_items,
              additional_output_items, additional_output_experiences, processing_input_slot,
              completed_batch_cycle, notified_batch_cycle
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(furnace_id) DO UPDATE SET
              owner_id=excluded.owner_id,
              state=excluded.state,
              input_item=excluded.input_item,
              fuel_item=excluded.fuel_item,
              output_item=excluded.output_item,
              recipe_key=excluded.recipe_key,
              cook_progress_ms=excluded.cook_progress_ms,
              cook_duration_ms=excluded.cook_duration_ms,
              burn_remaining_ms=excluded.burn_remaining_ms,
              fuel_duration_ms=excluded.fuel_duration_ms,
              last_advanced_at=excluded.last_advanced_at,
              cycle=excluded.cycle,
              settled_cycle=excluded.settled_cycle,
              revision=excluded.revision,
              updated_at=excluded.updated_at,
              output_experience=excluded.output_experience,
              processing_result=excluded.processing_result,
              processing_experience=excluded.processing_experience,
              furnace_type=excluded.furnace_type,
              furnace_index=excluded.furnace_index,
              fuel_efficiency_level=excluded.fuel_efficiency_level,
              smelting_speed_level=excluded.smelting_speed_level,
              input_slot_level=excluded.input_slot_level,
              fuel_slot_level=excluded.fuel_slot_level,
              output_slot_level=excluded.output_slot_level,
              offline_smelting_enabled=excluded.offline_smelting_enabled,
              auto_output_delivery_enabled=excluded.auto_output_delivery_enabled,
              completion_notification_enabled=excluded.completion_notification_enabled,
              additional_input_items=excluded.additional_input_items,
              additional_fuel_items=excluded.additional_fuel_items,
              additional_output_items=excluded.additional_output_items,
              additional_output_experiences=excluded.additional_output_experiences,
              processing_input_slot=excluded.processing_input_slot,
              completed_batch_cycle=excluded.completed_batch_cycle,
              notified_batch_cycle=excluded.notified_batch_cycle
            """;

    private final Logger logger;
    private final SnapshotWriteQueue writer;
    private final Object databaseLock = new Object();
    private Connection connection;

    /** 使用默认有界队列打开数据库并创建第一版数据表。 */
    public SqliteFurnaceRepository(Path databaseFile, Logger logger) {
        this(databaseFile, logger, SnapshotWriteQueue.DEFAULT_CAPACITY);
    }

    /** 使用指定关键任务容量打开数据库并创建第一版数据表。 */
    public SqliteFurnaceRepository(Path databaseFile, Logger logger, int writeQueueCapacity) {
        this.logger = logger;
        this.writer = new SnapshotWriteQueue("SQLite", writeQueueCapacity, logger, this::saveNow);
        try {
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
            initializeSchema();
        } catch (ClassNotFoundException | SQLException exception) {
            writer.shutdownNow();
            closeConnection();
            throw new IllegalStateException("无法初始化 KaFurnace SQLite", exception);
        }
    }

    /** 同步读取全部玩家熔炉并跳过损坏记录。 */
    @Override
    public List<FurnaceData> loadAll() {
        synchronized (databaseLock) {
            List<FurnaceData> loaded = new ArrayList<>();
            String sql = "SELECT * FROM virtual_furnaces ORDER BY owner_id, furnace_index";
            try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    try {
                        loaded.add(read(rows));
                    } catch (Exception exception) {
                        logger.log(Level.SEVERE, "跳过损坏的虚拟熔炉记录 owner=" + rows.getString("owner_id"), exception);
                    }
                }
            } catch (SQLException exception) {
                throw new IllegalStateException("无法读取 KaFurnace SQLite", exception);
            }
            return loaded;
        }
    }

    /** 同步读取指定玩家的全部熔炉，用于跨服按需加载。 */
    @Override
    public List<FurnaceData> loadOwner(UUID ownerId) {
        synchronized (databaseLock) {
            List<FurnaceData> loaded = new ArrayList<>();
            String sql = "SELECT * FROM virtual_furnaces WHERE owner_id = ? ORDER BY furnace_index";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, ownerId.toString());
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        try {
                            loaded.add(read(rows));
                        } catch (Exception exception) {
                            logger.log(Level.SEVERE, "跳过损坏的虚拟熔炉记录 owner=" + ownerId, exception);
                        }
                    }
                }
            } catch (SQLException exception) {
                throw new IllegalStateException("无法读取 KaFurnace SQLite", exception);
            }
            return loaded;
        }
    }

    /** 将数据副本提交到单线程写入队列。 */
    @Override
    public void save(FurnaceData data) {
        writer.save(data);
    }

    /** 在同一串行写入器中等待关键物品快照得到 SQLite 确认。 */
    @Override
    public void saveCritical(FurnaceData data) {
        writer.saveCritical(data);
    }

    /** 在单个事务中使用最终完整快照覆盖普通合并请求并等待 SQLite 写入完成。 */
    @Override
    public void flush(Collection<FurnaceData> data) {
        writer.flush(data, this::saveAllNow);
    }

    /** 在单个事务中阻塞写回多个关键快照。 */
    @Override
    public void saveCriticalAll(Collection<FurnaceData> data) {
        writer.saveCriticalAll(data, this::saveAllNow);
    }

    /** 刷新后关闭写线程与数据库连接。 */
    @Override
    public void close() {
        writer.close();
        synchronized (databaseLock) {
            closeConnection();
        }
    }

    /** 启用 WAL 并创建首版发布使用的完整数据表。 */
    private void initializeSchema() throws SQLException {
        synchronized (databaseLock) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA synchronous=FULL");
                createCurrentTable(statement, "virtual_furnaces");
                statement.execute("""
                        CREATE UNIQUE INDEX IF NOT EXISTS idx_virtual_furnaces_owner_position
                        ON virtual_furnaces(owner_id, furnace_index)
                        """);
                statement.execute("""
                        CREATE INDEX IF NOT EXISTS idx_virtual_furnaces_owner
                        ON virtual_furnaces(owner_id)
                        """);
                statement.execute("PRAGMA user_version=1");
            }
        }
    }

    /** 创建当前多熔炉快照表结构。 */
    private void createCurrentTable(Statement statement, String tableName) throws SQLException {
        statement.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                  furnace_id TEXT NOT NULL PRIMARY KEY,
                  owner_id TEXT NOT NULL,
                  state TEXT NOT NULL,
                  input_item BLOB,
                  fuel_item BLOB,
                  output_item BLOB,
                  recipe_key TEXT,
                  cook_progress_ms INTEGER NOT NULL,
                  cook_duration_ms INTEGER NOT NULL,
                  burn_remaining_ms INTEGER NOT NULL,
                  fuel_duration_ms INTEGER NOT NULL,
                  last_advanced_at INTEGER NOT NULL,
                  cycle INTEGER NOT NULL,
                  settled_cycle INTEGER NOT NULL,
                  revision INTEGER NOT NULL,
                  updated_at INTEGER NOT NULL,
                  output_experience REAL NOT NULL,
                  processing_result BLOB,
                  processing_experience REAL NOT NULL DEFAULT 0,
                  furnace_type TEXT NOT NULL,
                  furnace_index INTEGER NOT NULL CHECK(furnace_index > 0),
                  fuel_efficiency_level INTEGER NOT NULL DEFAULT 1,
                  smelting_speed_level INTEGER NOT NULL DEFAULT 1,
                  input_slot_level INTEGER NOT NULL DEFAULT 1,
                  fuel_slot_level INTEGER NOT NULL DEFAULT 1,
                  output_slot_level INTEGER NOT NULL DEFAULT 1,
                  offline_smelting_enabled INTEGER NOT NULL DEFAULT 0,
                  auto_output_delivery_enabled INTEGER NOT NULL DEFAULT 0,
                  completion_notification_enabled INTEGER NOT NULL DEFAULT 0,
                  additional_input_items BLOB,
                  additional_fuel_items BLOB,
                  additional_output_items BLOB,
                  additional_output_experiences BLOB,
                  processing_input_slot INTEGER NOT NULL DEFAULT 0,
                  completed_batch_cycle INTEGER NOT NULL DEFAULT 0,
                  notified_batch_cycle INTEGER NOT NULL DEFAULT 0
                )
                """.formatted(tableName));
    }

    /** 在单写线程中序列化并原子 UPSERT 一个玩家快照。 */
    private void saveNow(FurnaceData data) throws Exception {
        synchronized (databaseLock) {
            try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
                JdbcFurnaceDataMapper.bind(statement, data);
                statement.executeUpdate();
            }
        }
    }

    /** 在单写线程的单个事务中批量 UPSERT 多个快照。 */
    private void saveAllNow(List<FurnaceData> data) throws Exception {
        synchronized (databaseLock) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
                for (FurnaceData snapshot : data) {
                    JdbcFurnaceDataMapper.bind(statement, snapshot);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }
    }

    /** 尽力关闭可能已经打开的 SQLite 连接并清空引用。 */
    private void closeConnection() {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException exception) {
            logger.log(Level.WARNING, "关闭 KaFurnace SQLite 失败", exception);
        } finally {
            connection = null;
        }
    }

    /** 将当前查询行反序列化为完整领域数据副本。 */
    private FurnaceData read(ResultSet rows) throws Exception {
        return JdbcFurnaceDataMapper.read(rows);
    }
}
