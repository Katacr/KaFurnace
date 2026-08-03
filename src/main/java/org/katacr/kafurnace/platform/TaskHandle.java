package org.katacr.kafurnace.platform;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** 统一封装 BukkitTask 与 Folia ScheduledTask 的取消操作。 */
public final class TaskHandle {
    public static final TaskHandle NOOP = new TaskHandle(() -> {
    });

    private final Runnable cancelAction;
    private final AtomicBoolean cancelled = new AtomicBoolean();

    /** 创建最多执行一次指定取消动作的任务句柄。 */
    public TaskHandle(Runnable cancelAction) {
        this.cancelAction = Objects.requireNonNull(cancelAction, "cancelAction");
    }

    /** 幂等取消底层调度任务。 */
    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            cancelAction.run();
        }
    }
}
