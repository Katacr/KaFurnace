package org.katacr.kafurnace.storage;

import java.util.Collection;
import java.util.List;
import org.katacr.kafurnace.furnace.FurnaceData;

/** 定义虚拟熔炉加载、异步保存和关闭刷新边界。 */
public interface FurnaceRepository extends AutoCloseable {
    /** 在插件启动阶段同步加载全部熔炉。 */
    List<FurnaceData> loadAll();

    /** 将一个不可变数据副本排入持久化队列。 */
    void save(FurnaceData data);

    /** 在关闭前保存全部数据并等待队列写完。 */
    void flush(Collection<FurnaceData> data);

    /** 关闭持久化线程和数据库连接。 */
    @Override
    void close();
}
