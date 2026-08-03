package org.katacr.kafurnace.storage;

/** 表示关键熔炉快照未能得到数据库确认，调用方必须回滚物品事务。 */
public final class FurnacePersistenceException extends RuntimeException {
    /** 使用明确操作说明和底层原因创建持久化异常。 */
    public FurnacePersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
