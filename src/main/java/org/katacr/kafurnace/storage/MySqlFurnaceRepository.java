package org.katacr.kafurnace.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.katacr.kafurnace.furnace.FurnaceData;

/** 使用串行写队列和 MySQL UPSERT 持久化虚拟熔炉完整快照。 */
public final class MySqlFurnaceRepository implements FurnaceRepository {
    static final String UPSERT = """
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
            ON DUPLICATE KEY UPDATE
              owner_id=VALUES(owner_id),
              state=VALUES(state),
              input_item=VALUES(input_item),
              fuel_item=VALUES(fuel_item),
              output_item=VALUES(output_item),
              recipe_key=VALUES(recipe_key),
              cook_progress_ms=VALUES(cook_progress_ms),
              cook_duration_ms=VALUES(cook_duration_ms),
              burn_remaining_ms=VALUES(burn_remaining_ms),
              fuel_duration_ms=VALUES(fuel_duration_ms),
              last_advanced_at=VALUES(last_advanced_at),
              cycle=VALUES(cycle),
              settled_cycle=VALUES(settled_cycle),
              revision=VALUES(revision),
              updated_at=VALUES(updated_at),
              output_experience=VALUES(output_experience),
              processing_result=VALUES(processing_result),
              processing_experience=VALUES(processing_experience),
              furnace_type=VALUES(furnace_type),
              furnace_index=VALUES(furnace_index),
              fuel_efficiency_level=VALUES(fuel_efficiency_level),
              smelting_speed_level=VALUES(smelting_speed_level),
              input_slot_level=VALUES(input_slot_level),
              fuel_slot_level=VALUES(fuel_slot_level),
              output_slot_level=VALUES(output_slot_level),
              offline_smelting_enabled=VALUES(offline_smelting_enabled),
              auto_output_delivery_enabled=VALUES(auto_output_delivery_enabled),
              completion_notification_enabled=VALUES(completion_notification_enabled),
              additional_input_items=VALUES(additional_input_items),
              additional_fuel_items=VALUES(additional_fuel_items),
              additional_output_items=VALUES(additional_output_items),
              additional_output_experiences=VALUES(additional_output_experiences),
              processing_input_slot=VALUES(processing_input_slot),
              completed_batch_cycle=VALUES(completed_batch_cycle),
              notified_batch_cycle=VALUES(notified_batch_cycle)
            """;

    private final Logger logger;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final SnapshotWriteQueue writer;
    private final Object databaseLock = new Object();
    private Connection connection;

    /** 使用默认有界队列校验连接配置、打开 MySQL 并创建首版数据表。 */
    public MySqlFurnaceRepository(
            String host,
            int port,
            String database,
            String username,
            String password,
            String parameters,
            Logger logger
    ) {
        this(
                host, port, database, username, password, parameters, logger,
                SnapshotWriteQueue.DEFAULT_CAPACITY
        );
    }

    /** 使用指定关键任务容量打开 MySQL，并创建首版数据表。 */
    public MySqlFurnaceRepository(
            String host,
            int port,
            String database,
            String username,
            String password,
            String parameters,
            Logger logger,
            int writeQueueCapacity
    ) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.jdbcUrl = buildJdbcUrl(host, port, database, parameters);
        this.username = Objects.requireNonNull(username, "username");
        this.password = password == null ? "" : password;
        this.writer = new SnapshotWriteQueue("MySQL", writeQueueCapacity, logger, this::saveNow);
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
            this.connection = openConnection();
            initializeSchema();
        } catch (ClassNotFoundException | SQLException exception) {
            writer.shutdownNow();
            closeConnection();
            throw new IllegalStateException("无法初始化 KaFurnace MySQL", exception);
        }
    }

    /** 同步读取全部玩家熔炉并跳过单条损坏记录。 */
    @Override
    public List<FurnaceData> loadAll() {
        synchronized (databaseLock) {
            List<FurnaceData> loaded = new ArrayList<>();
            String sql = "SELECT * FROM virtual_furnaces ORDER BY owner_id, furnace_index";
            try (Statement statement = usableConnection().createStatement();
                 ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    try {
                        loaded.add(JdbcFurnaceDataMapper.read(rows));
                    } catch (Exception exception) {
                        logger.log(Level.SEVERE, "跳过损坏的 MySQL 虚拟熔炉记录 owner="
                                + rows.getString("owner_id"), exception);
                    }
                }
            } catch (SQLException exception) {
                throw new IllegalStateException("无法读取 KaFurnace MySQL", exception);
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
            try (PreparedStatement statement = usableConnection().prepareStatement(sql)) {
                statement.setString(1, ownerId.toString());
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        try {
                            loaded.add(JdbcFurnaceDataMapper.read(rows));
                        } catch (Exception exception) {
                            logger.log(Level.SEVERE, "跳过损坏的 MySQL 虚拟熔炉记录 owner=" + ownerId, exception);
                        }
                    }
                }
            } catch (SQLException exception) {
                throw new IllegalStateException("无法读取 KaFurnace MySQL", exception);
            }
            return loaded;
        }
    }

    /** 将不可变数据副本提交到 MySQL 单写队列。 */
    @Override
    public void save(FurnaceData data) {
        writer.save(data);
    }

    /** 在同一串行写入器中等待关键物品快照得到 MySQL 确认。 */
    @Override
    public void saveCritical(FurnaceData data) {
        writer.saveCritical(data);
    }

    /** 在单个事务中使用最终完整快照覆盖普通合并请求并等待 MySQL 写入完成。 */
    @Override
    public void flush(Collection<FurnaceData> data) {
        writer.flush(data, this::saveAllNow);
    }

    /** 在单个事务中阻塞写回多个关键快照。 */
    @Override
    public void saveCriticalAll(Collection<FurnaceData> data) {
        writer.saveCriticalAll(data, this::saveAllNow);
    }

    /** 等待写线程停止并关闭 MySQL 连接。 */
    @Override
    public void close() {
        writer.close();
        synchronized (databaseLock) {
            closeConnection();
        }
    }

    /** 创建首版 MySQL 表；首版发布前不承担非 KaFurnace 旧表迁移。 */
    private void initializeSchema() throws SQLException {
        synchronized (databaseLock) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS virtual_furnaces (
                          furnace_id CHAR(36) NOT NULL PRIMARY KEY,
                          owner_id CHAR(36) NOT NULL,
                          state VARCHAR(32) NOT NULL,
                          input_item LONGBLOB,
                          fuel_item LONGBLOB,
                          output_item LONGBLOB,
                          recipe_key VARCHAR(255),
                          cook_progress_ms BIGINT NOT NULL,
                          cook_duration_ms BIGINT NOT NULL,
                          burn_remaining_ms BIGINT NOT NULL,
                          fuel_duration_ms BIGINT NOT NULL,
                          last_advanced_at BIGINT NOT NULL,
                          cycle BIGINT NOT NULL,
                          settled_cycle BIGINT NOT NULL,
                          revision BIGINT NOT NULL,
                          updated_at BIGINT NOT NULL,
                          output_experience DOUBLE NOT NULL,
                          processing_result LONGBLOB,
                          processing_experience DOUBLE NOT NULL DEFAULT 0,
                          furnace_type VARCHAR(32) NOT NULL,
                          furnace_index INT NOT NULL,
                          fuel_efficiency_level INT NOT NULL DEFAULT 1,
                          smelting_speed_level INT NOT NULL DEFAULT 1,
                          input_slot_level INT NOT NULL DEFAULT 1,
                          fuel_slot_level INT NOT NULL DEFAULT 1,
                          output_slot_level INT NOT NULL DEFAULT 1,
                          offline_smelting_enabled BOOLEAN NOT NULL DEFAULT FALSE,
                          auto_output_delivery_enabled BOOLEAN NOT NULL DEFAULT FALSE,
                          completion_notification_enabled BOOLEAN NOT NULL DEFAULT FALSE,
                          additional_input_items LONGBLOB,
                          additional_fuel_items LONGBLOB,
                          additional_output_items LONGBLOB,
                          additional_output_experiences BLOB,
                          processing_input_slot INT NOT NULL DEFAULT 0,
                          completed_batch_cycle BIGINT NOT NULL DEFAULT 0,
                          notified_batch_cycle BIGINT NOT NULL DEFAULT 0,
                          UNIQUE KEY idx_virtual_furnaces_owner_position (owner_id, furnace_index),
                          KEY idx_virtual_furnaces_owner (owner_id)
                        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                        """);
            }
        }
    }

    /** 在单写线程中 UPSERT 快照，连接失效时允许重连后重试一次。 */
    private void saveNow(FurnaceData data) throws Exception {
        synchronized (databaseLock) {
            executeSave(data, true);
        }
    }

    /** 执行一次写入，并只对 JDBC 连接类错误进行一次重试。 */
    private void executeSave(FurnaceData data, boolean allowRetry) throws Exception {
        try (PreparedStatement statement = usableConnection().prepareStatement(UPSERT)) {
            JdbcFurnaceDataMapper.bind(statement, data);
            statement.executeUpdate();
        } catch (SQLException exception) {
            if (allowRetry && isConnectionFailure(exception)) {
                closeConnection();
                executeSave(data, false);
                return;
            }
            throw exception;
        }
    }

    /** 在单写线程的单个事务中批量 UPSERT 多个快照。 */
    private void saveAllNow(List<FurnaceData> data) throws Exception {
        synchronized (databaseLock) {
            executeSaveAll(data, true);
        }
    }

    /** 执行一次批量写入，并只对 JDBC 连接类错误进行一次重试。 */
    private void executeSaveAll(List<FurnaceData> data, boolean allowRetry) throws Exception {
        Connection current = usableConnection();
        boolean previousAutoCommit = current.getAutoCommit();
        try {
            current.setAutoCommit(false);
            try (PreparedStatement statement = current.prepareStatement(UPSERT)) {
                for (FurnaceData snapshot : data) {
                    JdbcFurnaceDataMapper.bind(statement, snapshot);
                    statement.addBatch();
                }
                statement.executeBatch();
                current.commit();
            } catch (Exception exception) {
                current.rollback();
                throw exception;
            } finally {
                current.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException exception) {
            if (allowRetry && isConnectionFailure(exception)) {
                closeConnection();
                executeSaveAll(data, false);
                return;
            }
            throw exception;
        }
    }

    /** 返回可用连接，并在 MySQL 空闲超时关闭旧连接后重新建立。 */
    private Connection usableConnection() throws SQLException {
        if (connection == null || connection.isClosed() || !connection.isValid(2)) {
            closeConnection();
            connection = openConnection();
        }
        return connection;
    }

    /** 使用已校验的 JDBC 地址和凭据创建新连接。 */
    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    /** 尽力关闭当前连接并清空引用。 */
    private void closeConnection() {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException exception) {
            logger.log(Level.WARNING, "关闭 KaFurnace MySQL 连接失败", exception);
        } finally {
            connection = null;
        }
    }

    /** 判断 SQLState 是否表示可通过重连恢复的 JDBC 连接错误。 */
    private boolean isConnectionFailure(SQLException exception) {
        String state = exception.getSQLState();
        return state != null && state.startsWith("08");
    }

    /** 构建 MySQL JDBC 地址并拒绝会改变路径语义的数据库名。 */
    static String buildJdbcUrl(String host, int port, String database, String parameters) {
        String checkedHost = Objects.requireNonNull(host, "host").trim();
        String checkedDatabase = Objects.requireNonNull(database, "database").trim();
        if (checkedHost.isEmpty()) {
            throw new IllegalArgumentException("MySQL host must not be blank");
        }
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("MySQL port must be between 1 and 65535");
        }
        if (checkedDatabase.isEmpty() || checkedDatabase.matches(".*[/\\\\?#].*")) {
            throw new IllegalArgumentException("MySQL database contains unsupported URL characters");
        }
        String suffix = parameters == null ? "" : parameters.trim();
        if (!suffix.isEmpty() && !suffix.startsWith("?")) {
            suffix = "?" + suffix;
        }
        return "jdbc:mysql://" + checkedHost + ":" + port + "/" + checkedDatabase + suffix;
    }
}
