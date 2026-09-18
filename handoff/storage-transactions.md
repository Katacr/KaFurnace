# 模块交接：存储 / 业务事务 / 升级经济

> 包：`storage/`、`service/`、`upgrade/`。详细报告见 `handoff/research/storage-service-upgrade.md`。

## 现状

四层结构：「领域状态机 + 单写队列 + 关键事务阻塞确认 + 经济补偿」。

- `FurnaceService`（`service/`，625 行）是唯一业务入口：所有权校验、按炉加锁、推进引擎、决定 `save`/`saveCritical`。`ABSOLUTE_MAX_FURNACES=10`。
- `FurnaceRepository`（`storage/`）是持久化边界：`loadAll/save/saveCritical/flush/close`，只接收不可变 `FurnaceData`。
- `SnapshotWriteQueue`：合并普通快照 + 单线程串行关键快照，用 `revision` 防迟到旧快照覆盖。
- `UpgradeTransactionService`（`upgrade/`）：唯一收费入口，「先扣款、后落库、失败退款」。
- 后端：`SqliteFurnaceRepository` / `MySqlFurnaceRepository`，统一 36 列由 `JdbcFurnaceDataMapper` 绑定。

## 事务模式

通用：持有熔炉监视器 → `engine.advance` → 领域变更 → 生成 `FurnaceData` → `save/saveCritical`。

- 关键写（`saveCritical`）：购买、类型切换、升级、解锁、放入/取出物品、守恒扣除、通知认领。阻塞到 DB 确认，失败抛 `FurnacePersistenceException`，`persistCriticalOrRestore` 恢复完整 `FurnaceData`。
- 普通写（`save`）：纯进度推进，按炉 ID 合并异步写；纯计时变化仅由 `checkpoint`（默认 30s）落库，强杀可能回退到最近确认点。
- `advanceAll` 只对「物品/cycle/settledCycle/批次」变化即时落库。

## 存储要点

- 单线程 daemon 执行器，容量 `database.write_queue_capacity`（默认 256，最小 1），`AbortPolicy`。
- `revision` 三层保护：`newerSnapshot` 合并、`isAlreadyConfirmed` 短路、`saveCritical` 清理陈旧 pending。
- 关键失败后 5 秒熔断，期间新关键操作快速失败。
- SQLite：WAL + synchronous=NORMAL，`PRAGMA user_version=1`（只写不读）。MySQL：单连接、`isValid(2)` 重连、SQLState `08` 错误重试一次。
- UPSERT：SQLite `ON CONFLICT`，MySQL `ON DUPLICATE KEY UPDATE`。
- 编解码：`ItemStackCodec`/`DoubleListCodec`，additional 列表上限硬编码 5；DB 损坏记录 `loadAll` 跳过并记 SEVERE。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| 单线程执行器 | 关键写排在旧普通写之后，单连接不被并发使用 |
| `save` vs `saveCritical` | 分离异步进度与阻塞确认的所有权变更 |
| revision 防覆盖 | 迟到旧快照不得覆盖已确认新状态 |
| 整体 FurnaceData 回滚 | DB 与内存一致，含推进结果 |
| 先扣款后落库 + 幂等退款 | 不出现未付款成功；失败可补偿 |
| 启动不补算未知停机 | 未解锁离线熔炼置 PAUSED_OFFLINE |

## 踩过的坑

- `replaceInput` 变更后要二次 `advance` 取消旧配方；`replaceFuel` 只在变更前 advance。
- 类型切换被拒也要保存前置结算，否则丢失 advance 产物。
- 购买失败必须从内存移除（`:113-116`）。
- 代管（管理员代开）必须传所有者真实在线状态的 5/6 参重载，否则误判离线暂停。
- 完成通知幂等靠持久化（`revision+1` + `notifiedBatchCycle=completedBatchCycle`）。
- `updateUpgrades` 对 `LOCKED_SLOT_NOT_EMPTY` 返回 `Optional.of` 而非 empty；要区分用 `changeUpgrades`。
- 队列满时 `flush` 强制覆盖清空 pending；熔断期 `save` 被静默丢弃（数据仍在 pending）。
- 关闭顺序：`FurnaceService.close` 先 flush 再 close；`onDisable` 先 pauseAll 再 close。

## 跨服同步（v1.0.2）

`cross-server.enabled`（默认 false）开启后按玩家生命周期加载/写回：

- `FurnaceService.loadOwner(owner, now, writable)`：从 `repository.loadOwner` 加载或重载该 owner 全部熔炉；`writable` 决定是否参与写回。
- `releaseOwner(owner, now)`：结算为离线并 `repository.saveCriticalAll`（单事务阻塞）后 `removeOwnerFromMemory`；由 `FurnaceListener.onPlayerQuit` 通过 `KaFurnaceScheduler.runAsync` 在异步线程调用，不阻塞主线程。
- `persistOwner(owner)`：普通异步入队，用于关闭界面/单服退出。
- 只读访问（`list`/`snapshot`）触发 `ensureReadOnlyOwner`：由 `KaFurnace-owner-loader` 单线程异步加载并缓存，不阻塞请求线程；admin 路径（`snapshotByIndex`）走同步 `ensureWritableOwner`。
- `advanceAll`/`pauseAll`/`checkpoint`/`close` 只处理 `writableOwners`，避免旧内存快照覆盖其他子服。
- `SnapshotWriteQueue.saveCriticalAll` + `flush` 使用批量 `CheckedBatchWriter`，两仓库 `saveAllNow` 在单事务内 `addBatch/executeBatch`。
- `KaFurnaceScheduler.runAsync`：Bukkit `runTaskAsynchronously` / Folia `AsyncScheduler`。
- 启动不 `loadAll`；插件启用时对已在线玩家补加载一次。

## 写入时机（v1.0.2）

- 物品所有权事务：仍 `saveCritical` 主线程阻塞确认。
- 关闭界面/单服退出：`persistOwner` 异步提交。
- 跨服退出/转出：异步线程 `releaseOwner` 阻塞确认后释放。
- 插件卸载/关服：`pauseAll` + `close`（`flush` 阻塞）。
- SQLite：`synchronous=FULL`（原 NORMAL），已确认事务同步落盘。

## 待办 / 关注

- [ ] MySQL 单连接无连接池；远程延迟会占用主线程，无连接池/离线写缓存/持续退避。
- [ ] 多实例现由 `cross-server` 支持（按玩家生命周期，无分布式锁，依赖“玩家同一时刻只在一个子服”）。
- [ ] 无结构迁移：新增字段必须自行写迁移并同步 `FurnaceData`、`JdbcFurnaceDataMapper.bind/read`、两处建表与 UPSERT、两个测试。
- [ ] 无事件日志/自动备份/单炉回滚/损坏修复命令。
- [ ] SQLite↔MySQL 无自动搬迁，切换后端须停服人工处理。
- [ ] 经济退款再失败只记 SEVERE，需人工补偿。
- [ ] `MySqlFurnaceRepositoryTest` Javadoc「37 列」与实际 36 列不一致。
- [ ] `MySqlFurnaceRepositoryIntegrationTest` 默认跳过，不等同 MySQL 已验证。

## 相关测试

`service/FurnaceServiceTest`（18）、`storage/SnapshotWriteQueueTest`（4）、`storage/SqliteFurnaceRepositoryTest`（3）、`storage/MySqlFurnaceRepositoryTest`（3）、`storage/MySqlFurnaceRepositoryIntegrationTest`（1，默认跳过）、`upgrade/UpgradeTransactionServiceTest`（4）、`economy/PaymentServiceTest`（2）。
