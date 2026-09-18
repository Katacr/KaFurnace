package org.katacr.kafurnace.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.katacr.kafurnace.furnace.FurnaceData;

/** 合并普通快照并在同一有界串行写入器中确认关键物品事务。 */
final class SnapshotWriteQueue {
    static final int DEFAULT_CAPACITY = 256;
    private static final long FAILURE_RETRY_MILLIS = 5_000L;

    private final String backendName;
    private final Logger logger;
    private final CheckedWriter writer;
    private final ThreadPoolExecutor executor;
    private final Map<UUID, FurnaceData> pending = new ConcurrentHashMap<>();
    private final Map<UUID, Long> confirmedRevisions = new ConcurrentHashMap<>();
    private final AtomicBoolean drainScheduled = new AtomicBoolean();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicReference<Throwable> asynchronousFailure = new AtomicReference<>();
    private final AtomicLong retryNotBeforeMillis = new AtomicLong();

    /** 创建具有固定关键任务容量的单线程写入器。 */
    SnapshotWriteQueue(
            String backendName,
            int capacity,
            Logger logger,
            CheckedWriter writer
    ) {
        this.backendName = Objects.requireNonNull(backendName, "backendName");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.writer = Objects.requireNonNull(writer, "writer");
        int checkedCapacity = Math.max(1, capacity);
        this.executor = new ThreadPoolExecutor(
                1,
                1,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(checkedCapacity),
                runnable -> {
                    Thread thread = new Thread(runnable, "KaFurnace-" + backendName);
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    /** 按熔炉 ID 合并普通快照，并只排入一个后台排空任务。 */
    void save(FurnaceData data) {
        ensureAccepting();
        FurnaceData snapshot = Objects.requireNonNull(data, "data");
        if (isAlreadyConfirmed(snapshot)) {
            return;
        }
        pending.merge(snapshot.furnaceId(), snapshot, SnapshotWriteQueue::newerSnapshot);
        scheduleDrain();
    }

    /** 在所有旧写入之后确认关键快照，失败时向物品事务返回异常。 */
    void saveCritical(FurnaceData data) {
        ensureAccepting();
        FurnaceData snapshot = Objects.requireNonNull(data, "data");
        Throwable unavailable = asynchronousFailure.get();
        if (unavailable != null && System.currentTimeMillis() < retryNotBeforeMillis.get()) {
            throw new FurnacePersistenceException(backendName + " 数据库暂时不可用", unavailable);
        }
        runAndWait(() -> {
            pending.compute(snapshot.furnaceId(), (ignored, queued) ->
                    queued == null || queued.revision() <= snapshot.revision() ? null : queued
            );
            if (!isAlreadyConfirmed(snapshot)) {
                writer.write(snapshot);
                markConfirmed(snapshot);
            }
        }, "无法确认 KaFurnace " + backendName + " 关键快照");
        markRecovered();
        if (!pending.isEmpty()) {
            scheduleDrain();
        }
    }

    /** 丢弃已被最终快照覆盖的普通请求，并串行写入关闭快照。 */
    void flush(Collection<FurnaceData> data) {
        flush(data, snapshots -> {
            for (FurnaceData snapshot : snapshots) {
                writer.write(snapshot);
            }
        });
    }

    /** 丢弃已被最终快照覆盖的普通请求，并在单个批量写入中提交关闭快照。 */
    void flush(Collection<FurnaceData> data, CheckedBatchWriter batchWriter) {
        ensureAccepting();
        List<FurnaceData> snapshots = List.copyOf(data);
        runAndWait(() -> {
            pending.clear();
            if (!snapshots.isEmpty()) {
                batchWriter.writeAll(snapshots);
            }
            for (FurnaceData snapshot : snapshots) {
                markConfirmed(snapshot);
            }
        }, "无法刷新 KaFurnace " + backendName + " 最终快照");
        markRecovered();
    }

    /** 在单个批量写入中确认多个关键快照，供玩家退出等批量边界使用。 */
    void saveCriticalAll(Collection<FurnaceData> data, CheckedBatchWriter batchWriter) {
        ensureAccepting();
        List<FurnaceData> snapshots = List.copyOf(data);
        Throwable unavailable = asynchronousFailure.get();
        if (unavailable != null && System.currentTimeMillis() < retryNotBeforeMillis.get()) {
            throw new FurnacePersistenceException(backendName + " 数据库暂时不可用", unavailable);
        }
        runAndWait(() -> {
            List<FurnaceData> toWrite = new ArrayList<>(snapshots.size());
            for (FurnaceData snapshot : snapshots) {
                pending.compute(snapshot.furnaceId(), (ignored, queued) ->
                        queued == null || queued.revision() <= snapshot.revision() ? null : queued
                );
                if (!isAlreadyConfirmed(snapshot)) {
                    toWrite.add(snapshot);
                }
            }
            if (!toWrite.isEmpty()) {
                batchWriter.writeAll(toWrite);
                for (FurnaceData snapshot : toWrite) {
                    markConfirmed(snapshot);
                }
            }
        }, "无法确认 KaFurnace " + backendName + " 批量关键快照");
        markRecovered();
        if (!pending.isEmpty()) {
            scheduleDrain();
        }
    }

    /** 停止接收任务并等待已经提交的数据库工作结束。 */
    void close() {
        accepting.set(false);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30L, TimeUnit.SECONDS)) {
                logger.warning("KaFurnace " + backendName + " 写线程未在 30 秒内停止");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /** 初始化失败时立即停止尚未开始的写入任务。 */
    void shutdownNow() {
        accepting.set(false);
        pending.clear();
        executor.shutdownNow();
    }

    /** 排入一次普通快照排空任务；数据库冷却期间等待后续保存或最终刷新重试。 */
    private void scheduleDrain() {
        if (System.currentTimeMillis() < retryNotBeforeMillis.get()) {
            return;
        }
        if (!drainScheduled.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(this::drainPending);
        } catch (RuntimeException exception) {
            drainScheduled.set(false);
            recordFailure(exception, null);
        }
    }

    /** 逐个取走当前最新快照，首次失败后保留失败项并停止本轮重试。 */
    private void drainPending() {
        try {
            while (true) {
                FurnaceData snapshot = takeOnePending();
                if (snapshot == null) {
                    return;
                }
                try {
                    if (!isAlreadyConfirmed(snapshot)) {
                        writer.write(snapshot);
                        markConfirmed(snapshot);
                    }
                    markRecovered();
                } catch (Exception exception) {
                    pending.merge(snapshot.furnaceId(), snapshot, SnapshotWriteQueue::newerSnapshot);
                    recordFailure(exception, snapshot);
                    return;
                }
            }
        } finally {
            drainScheduled.set(false);
            if (!pending.isEmpty() && System.currentTimeMillis() >= retryNotBeforeMillis.get()) {
                scheduleDrain();
            }
        }
    }

    /** 从合并表中原子取出任意一个仍为当前值的快照。 */
    private FurnaceData takeOnePending() {
        for (Map.Entry<UUID, FurnaceData> entry : pending.entrySet()) {
            if (pending.remove(entry.getKey(), entry.getValue())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** 在串行写入器中执行关键任务，并在被中断时继续等待确定的数据库结果。 */
    private void runAndWait(CheckedTask task, String failureMessage) {
        Future<?> future;
        try {
            future = executor.submit(() -> {
                try {
                    task.run();
                } catch (Exception exception) {
                    throw new WriteRuntimeException(exception);
                }
            });
        } catch (RuntimeException exception) {
            recordFailure(exception, null);
            throw new FurnacePersistenceException(failureMessage, exception);
        }

        boolean interrupted = false;
        try {
            while (true) {
                try {
                    future.get();
                    return;
                } catch (InterruptedException exception) {
                    interrupted = true;
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() instanceof WriteRuntimeException wrapped
                            ? wrapped.getCause()
                            : exception.getCause();
                    recordFailure(cause, null);
                    throw new FurnacePersistenceException(failureMessage, cause);
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** 记录一次后端失败并开启短暂熔断，避免每次玩家点击都触发网络超时。 */
    private void recordFailure(Throwable failure, FurnaceData snapshot) {
        retryNotBeforeMillis.set(System.currentTimeMillis() + FAILURE_RETRY_MILLIS);
        if (asynchronousFailure.getAndSet(failure) == null) {
            String owner = snapshot == null ? "unknown" : snapshot.ownerId().toString();
            logger.log(Level.SEVERE, "KaFurnace " + backendName + " 写入失败 owner=" + owner, failure);
        }
    }

    /** 数据库恢复后清除熔断状态并记录一次恢复日志。 */
    private void markRecovered() {
        retryNotBeforeMillis.set(0L);
        if (asynchronousFailure.getAndSet(null) != null) {
            logger.info("KaFurnace " + backendName + " 写入已恢复");
        }
    }

    /** 拒绝在关闭阶段继续排入可能无法持久化的新状态。 */
    private void ensureAccepting() {
        if (!accepting.get()) {
            throw new FurnacePersistenceException(
                    "KaFurnace " + backendName + " 写入器已经关闭",
                    new IllegalStateException("writer closed")
            );
        }
    }

    /** 判断同一熔炉的相同或更新修订是否已经得到数据库确认。 */
    private boolean isAlreadyConfirmed(FurnaceData snapshot) {
        return confirmedRevisions.getOrDefault(snapshot.furnaceId(), -1L) >= snapshot.revision();
    }

    /** 记录数据库已确认的最高修订号，供迟到的普通快照执行顺序保护。 */
    private void markConfirmed(FurnaceData snapshot) {
        confirmedRevisions.merge(snapshot.furnaceId(), snapshot.revision(), Math::max);
    }

    /** 在同一熔炉的普通快照中保留修订号较新的值。 */
    private static FurnaceData newerSnapshot(FurnaceData current, FurnaceData incoming) {
        return incoming.revision() >= current.revision() ? incoming : current;
    }

    /** 定义一次可以抛出数据库或物品序列化异常的实际快照写入。 */
    @FunctionalInterface
    interface CheckedWriter {
        void write(FurnaceData data) throws Exception;
    }

    /** 定义一次在单个事务中写入多个快照的批量写入。 */
    @FunctionalInterface
    interface CheckedBatchWriter {
        void writeAll(List<FurnaceData> data) throws Exception;
    }

    /** 定义一次可以抛出受检异常的串行写入任务。 */
    @FunctionalInterface
    private interface CheckedTask {
        void run() throws Exception;
    }

    /** 把写线程中的受检异常传递给 Future 调用方。 */
    private static final class WriteRuntimeException extends RuntimeException {
        private WriteRuntimeException(Throwable cause) {
            super(cause);
        }
    }
}
