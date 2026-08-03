package org.katacr.kafurnace.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 验证跨平台任务句柄不会重复取消底层任务。 */
class TaskHandleTest {
    /** 验证多次取消只执行一次底层取消动作。 */
    @Test
    void cancellationIsIdempotent() {
        AtomicInteger cancellations = new AtomicInteger();
        TaskHandle handle = new TaskHandle(cancellations::incrementAndGet);

        handle.cancel();
        handle.cancel();

        assertEquals(1, cancellations.get());
    }
}
