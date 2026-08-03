package org.katacr.kafurnace.furnace;

/** 表示虚拟熔炉当前可对外展示的运行状态。 */
public enum FurnaceState {
    IDLE,
    RUNNING,
    PAUSED_OFFLINE,
    BLOCKED_OUTPUT
}
