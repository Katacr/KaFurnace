package org.katacr.kafurnace.storage;

import java.util.Collection;
import java.util.List;
import org.katacr.kafurnace.furnace.FurnaceData;

/** 定义虚拟熔炉加载、合并保存、关键持久化和关闭刷新边界。 */
public interface FurnaceRepository extends AutoCloseable {
    /** 在插件启动阶段同步加载全部熔炉。 */
    List<FurnaceData> loadAll();

    /** 将一个不可变数据副本排入持久化队列。 */
    void save(FurnaceData data);

    /** 持久化涉及玩家物品所有权的快照，数据库确认前不得返回。 */
    void saveCritical(FurnaceData data);

    /** 在关闭前保存全部数据并等待队列写完。 */
    void flush(Collection<FurnaceData> data);

    /** 关闭持久化线程和数据库连接。 */
    @Override
    void close();
}
