package org.katacr.kafurnace.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;

/** 验证有界快照写队列的合并、修订顺序、拒绝和恢复语义。 */
class SnapshotWriteQueueTest {
    /** 验证写入忙碌期间同一熔炉的普通快照只保留最新修订。 */
    @Test
    void coalescesPendingSnapshotsByFurnaceId() throws Exception {
        List<Long> written = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondWritten = new CountDownLatch(1);
        SnapshotWriteQueue queue = new SnapshotWriteQueue("test", 8, Logger.getAnonymousLogger(), data -> {
            written.add(data.revision());
            if (data.revision() == 1L) {
                firstStarted.countDown();
                assertTrue(releaseFirst.await(2L, TimeUnit.SECONDS));
            } else {
                secondWritten.countDown();
            }
        });

        try {
            UUID furnaceId = UUID.randomUUID();
            queue.save(data(furnaceId, 1L));
            assertTrue(firstStarted.await(2L, TimeUnit.SECONDS));
            queue.save(data(furnaceId, 2L));
            queue.save(data(furnaceId, 3L));
            releaseFirst.countDown();

            assertTrue(secondWritten.await(2L, TimeUnit.SECONDS));
            assertEquals(List.of(1L, 3L), written);
        } finally {
            releaseFirst.countDown();
            queue.close();
        }
    }

    /** 验证关键新快照确认后，写入途中到达的旧普通快照不会回退数据库。 */
    @Test
    void staleSnapshotCannotOverwriteConfirmedCriticalRevision() throws Exception {
        List<Long> written = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch criticalStarted = new CountDownLatch(1);
        CountDownLatch releaseCritical = new CountDownLatch(1);
        SnapshotWriteQueue queue = new SnapshotWriteQueue("test", 8, Logger.getAnonymousLogger(), data -> {
            written.add(data.revision());
            if (data.revision() == 5L) {
                criticalStarted.countDown();
                assertTrue(releaseCritical.await(2L, TimeUnit.SECONDS));
            }
        });
        ExecutorService caller = Executors.newSingleThreadExecutor();

        try {
            UUID furnaceId = UUID.randomUUID();
            Future<?> critical = caller.submit(() -> queue.saveCritical(data(furnaceId, 5L)));
            assertTrue(criticalStarted.await(2L, TimeUnit.SECONDS));
            queue.save(data(furnaceId, 4L));
            releaseCritical.countDown();
            critical.get(2L, TimeUnit.SECONDS);
            queue.flush(List.of());

            assertEquals(List.of(5L), written);
        } finally {
            releaseCritical.countDown();
            caller.shutdownNow();
            queue.close();
        }
    }

    /** 验证异步失败会短路关键事务，而成功的最终刷新可以恢复写入器。 */
    @Test
    void rejectsDuringFailureCooldownAndRecoversAfterFlush() throws Exception {
        AtomicBoolean failNext = new AtomicBoolean(true);
        CountDownLatch failureRecorded = new CountDownLatch(1);
        List<Long> written = java.util.Collections.synchronizedList(new ArrayList<>());
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new FailureSignalHandler(failureRecorded));
        SnapshotWriteQueue queue = new SnapshotWriteQueue("test", 8, logger, data -> {
            if (failNext.compareAndSet(true, false)) {
                throw new IllegalStateException("database unavailable");
            }
            written.add(data.revision());
        });

        try {
            UUID furnaceId = UUID.randomUUID();
            queue.save(data(furnaceId, 1L));
            assertTrue(failureRecorded.await(2L, TimeUnit.SECONDS));
            assertThrows(FurnacePersistenceException.class, () ->
                    queue.saveCritical(data(furnaceId, 2L))
            );

            queue.flush(List.of(data(furnaceId, 2L)));
            queue.saveCritical(data(furnaceId, 3L));

            assertEquals(List.of(2L, 3L), written);
        } finally {
            queue.close();
        }
    }

    /** 验证容量耗尽时关键事务会立即收到明确拒绝而不是静默丢失。 */
    @Test
    void rejectsCriticalSubmissionWhenBoundedQueueIsFull() throws Exception {
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch contendersReady = new CountDownLatch(3);
        CountDownLatch startContenders = new CountDownLatch(1);
        CountDownLatch rejected = new CountDownLatch(2);
        SnapshotWriteQueue queue = new SnapshotWriteQueue("test", 1, Logger.getAnonymousLogger(), data -> {
            if (data.revision() == 1L) {
                firstStarted.countDown();
                assertTrue(releaseFirst.await(2L, TimeUnit.SECONDS));
            }
        });
        ExecutorService callers = Executors.newFixedThreadPool(4);

        try {
            Future<?> active = callers.submit(() -> queue.saveCritical(data(UUID.randomUUID(), 1L)));
            assertTrue(firstStarted.await(2L, TimeUnit.SECONDS));
            List<Future<?>> contenders = new ArrayList<>();
            for (long revision = 2L; revision <= 4L; revision++) {
                long submittedRevision = revision;
                contenders.add(callers.submit(() -> {
                    contendersReady.countDown();
                    try {
                        assertTrue(startContenders.await(2L, TimeUnit.SECONDS));
                        queue.saveCritical(data(UUID.randomUUID(), submittedRevision));
                    } catch (FurnacePersistenceException exception) {
                        rejected.countDown();
                        throw exception;
                    }
                    return null;
                }));
            }
            assertTrue(contendersReady.await(2L, TimeUnit.SECONDS));
            startContenders.countDown();
            assertTrue(rejected.await(2L, TimeUnit.SECONDS));
            releaseFirst.countDown();
            active.get(2L, TimeUnit.SECONDS);
            long rejectedCount = contenders.stream().filter(Future::isDone).count();
            assertTrue(rejectedCount >= 2L);
        } finally {
            startContenders.countDown();
            releaseFirst.countDown();
            callers.shutdownNow();
            queue.close();
        }
    }

    /** 创建仅带标识和修订号的空熔炉快照。 */
    private FurnaceData data(UUID furnaceId, long revision) {
        return new FurnaceData(
                furnaceId, UUID.randomUUID(), FurnaceState.IDLE,
                null, null, null, null, null,
                0L, 0L, 0L, 0L, 0L,
                0L, 0L, revision, 0L, 0.0D, 0.0D,
                FurnaceType.FURNACE, 1, FurnaceUpgradeState.initial(),
                List.of(), List.of(), List.of(), List.of(),
                0, 0L, 0L
        );
    }

    /** 把队列严重日志转换成测试同步信号，确保熔断状态已经完成记录。 */
    private static final class FailureSignalHandler extends Handler {
        private final CountDownLatch failureRecorded;

        /** 创建绑定指定失败信号的日志处理器。 */
        private FailureSignalHandler(CountDownLatch failureRecorded) {
            this.failureRecorded = failureRecorded;
        }

        /** 在收到严重写入日志后释放等待中的测试线程。 */
        @Override
        public void publish(LogRecord record) {
            if (record != null && record.getLevel().intValue() >= java.util.logging.Level.SEVERE.intValue()) {
                failureRecorded.countDown();
            }
        }

        /** 测试日志处理器不缓存记录，无需刷新。 */
        @Override
        public void flush() {
        }

        /** 测试日志处理器不持有外部资源。 */
        @Override
        public void close() {
        }
    }
}
