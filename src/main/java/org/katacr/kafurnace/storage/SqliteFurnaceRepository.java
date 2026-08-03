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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;

/** 使用单写线程和 SQLite 原子 UPSERT 持久化虚拟熔炉完整快照。 */
public final class SqliteFurnaceRepository implements FurnaceRepository {
    private static final String UPSERT = """
            INSERT INTO virtual_furnaces (
              furnace_id, owner_id, state, input_item, fuel_item, output_item,
              recipe_key, cook_progress_ms, cook_duration_ms, burn_remaining_ms,
              fuel_duration_ms, last_advanced_at, cycle, settled_cycle,
              revision, updated_at, output_experience
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(owner_id) DO UPDATE SET
              furnace_id=excluded.furnace_id,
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
              output_experience=excluded.output_experience
            """;

    private final Logger logger;
    private final ExecutorService writer;
    private final Object databaseLock = new Object();
    private final AtomicReference<Throwable> writeFailure = new AtomicReference<>();
    private Connection connection;

    /** 打开数据库并创建第一版数据表。 */
    public SqliteFurnaceRepository(Path databaseFile, Logger logger) {
        this.logger = logger;
        this.writer = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "KaFurnace-SQLite");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
            initializeSchema();
        } catch (ClassNotFoundException | SQLException exception) {
            throw new IllegalStateException("无法初始化 KaFurnace SQLite", exception);
        }
    }

    /** 同步读取全部玩家熔炉并跳过损坏记录。 */
    @Override
    public List<FurnaceData> loadAll() {
        synchronized (databaseLock) {
            List<FurnaceData> loaded = new ArrayList<>();
            String sql = "SELECT * FROM virtual_furnaces";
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

    /** 将数据副本提交到单线程写入队列。 */
    @Override
    public void save(FurnaceData data) {
        writer.execute(() -> saveNow(data));
    }

    /** 排入全部快照并等待先前写入完成。 */
    @Override
    public void flush(Collection<FurnaceData> data) {
        for (FurnaceData furnace : data) {
            save(furnace);
        }
        try {
            writer.submit(() -> { }).get(30L, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("等待 KaFurnace SQLite 刷新超时", exception);
        }
        Throwable failure = writeFailure.getAndSet(null);
        if (failure != null) {
            throw new IllegalStateException("KaFurnace SQLite 存在未成功的快照写入", failure);
        }
    }

    /** 刷新后关闭写线程与数据库连接。 */
    @Override
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30L, TimeUnit.SECONDS)) {
                logger.warning("KaFurnace SQLite 写线程未在 30 秒内停止");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        synchronized (databaseLock) {
            try {
                connection.close();
            } catch (SQLException exception) {
                logger.log(Level.WARNING, "关闭 KaFurnace SQLite 失败", exception);
            }
        }
    }

    /** 启用 WAL 并创建第一版完整快照表。 */
    private void initializeSchema() throws SQLException {
        synchronized (databaseLock) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA synchronous=NORMAL");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS virtual_furnaces (
                          furnace_id TEXT NOT NULL,
                          owner_id TEXT NOT NULL UNIQUE,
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
                          output_experience REAL NOT NULL
                        )
                        """);
            }
        }
    }

    /** 在单写线程中序列化并原子 UPSERT 一个玩家快照。 */
    private void saveNow(FurnaceData data) {
        synchronized (databaseLock) {
            try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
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
                statement.executeUpdate();
            } catch (Exception exception) {
                writeFailure.set(exception);
                logger.log(Level.SEVERE, "保存虚拟熔炉失败 owner=" + data.ownerId(), exception);
            }
        }
    }

    /** 将当前查询行反序列化为完整领域数据副本。 */
    private FurnaceData read(ResultSet rows) throws Exception {
        return new FurnaceData(
                UUID.fromString(rows.getString("furnace_id")),
                UUID.fromString(rows.getString("owner_id")),
                FurnaceState.valueOf(rows.getString("state")),
                ItemStackCodec.decode(rows.getBytes("input_item")),
                ItemStackCodec.decode(rows.getBytes("fuel_item")),
                ItemStackCodec.decode(rows.getBytes("output_item")),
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
                rows.getDouble("output_experience")
        );
    }
}
