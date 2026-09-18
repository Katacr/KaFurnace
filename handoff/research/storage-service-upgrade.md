# 调研报告：存储 / 业务服务 / 升级经济（storage / service / upgrade）

> 范围：`src/main/java/org/katacr/kafurnace/{storage,service,upgrade}` 全部文件。
> 结论：四层结构「领域状态机 + 单写队列 + 关键事务阻塞确认 + 经济补偿」。`FurnaceService` 是唯一业务入口，`FurnaceRepository` 是持久化边界，`UpgradeTransactionService` 负责「先扣款、后落库、失败退款」。
>
> 注：本报告为 1.0.2 之前的代码快照。1.0.2 起新增跨服按需加载、`saveCriticalAll` 批量事务、异步生命周期写回与 SQLite `synchronous=FULL`，以 `handoff/storage-transactions.md` 为准。

## 0. 总体结论

- 职责分层：`upgrade` 只做价格/扣款/补偿与权限判定；`service` 做所有权校验、按熔炉加锁、推进引擎、决定 `save`/`saveCritical`；`storage` 只接收不可变 `FurnaceData`，不反向调用领域。
- 事务边界：改变玩家物品所有权/购买/升级/炉型/通知认领 → `saveCritical`（阻塞到 DB 确认，失败抛 `FurnacePersistenceException` 并回滚内存）；纯进度推进 → 合并式 `save`（异步，检查点兜底）。
- 并发：进程内按熔炉对象监视器串行；仓库侧单一 daemon 写线程串行所有 JDBC，用 `revision` 做旧快照顺序保护。
- 经济补偿：`UpgradeTransactionService.paid()` 是唯一收费入口，任一步失败 `Receipt.refund()`（幂等）；退款失败只记 `SEVERE`。

## 1. 类职责与关键 public 方法

### service/FurnaceService.java（625 行）
`furnacesById: ConcurrentHashMap<UUID, VirtualFurnace> :27`，`ABSOLUTE_MAX_FURNACES = 10 :25`。

| 方法 | 行号 | 说明 |
| --- | --- | --- |
| 构造 `(engine,repo)` / `(…,loadedAt)` / `(…,maxFurnaces)` | `:33 :38 :43` | 启动 `loadAll()`，逐条 restore + `rebaseAsOffline`，返回 true 时 `save`（`:55-61`） |
| `getOrCreate(owner,now)` | `:65` | 取第一座，无则免费创建 |
| `ensureInitialFurnaces(owner,count,now)` | `:70` | synchronized，补足到 count，不删已有 |
| `list(owner)` | `:84` | 按 furnaceIndex 升序快照 |
| `purchase(owner,now)` | `:89` | 分配最小空闲序号，创建并 `saveCritical` |
| `nextPurchasableIndex(owner)` | `:122` | 下一个可购买序号 |
| `changeType(owner,id,newType,now)` | `:142` | 完全空置时切换 |
| `updateUpgrades` / `changeUpgrades` | `:170 / :181` | 原子替换升级状态；降级锁住非空槽拒绝 |
| `settleOnline(owner,now)/(owner,id,now)/settle(...)` | `:207 :213 :218` | 按真实/代管在线状态结算 |
| `replaceInput(...)` ×4 | `:229 :235 :240 :251` | 校验槽位已解锁，关键写 |
| `replaceFuel(...)` ×4 | `:274 :280 :285 :296` | 同上 |
| `extractOutput(...)` ×4 | `:318 :324 :334 :345` | 提取产物+经验，关键写 |
| `forfeitDisplayedItem(...)` | `:371 :377` | 显示物守恒兜底扣除 |
| `snapshot(owner)` / `(owner,id)` / `snapshotByIndex` | `:396 :401 :406` | 只读快照 |
| `claimCompletionNotification(owner,id,now)` | `:414` | 原子认领完成批次 + `saveCritical` 防重复 |
| `advanceAll(now, ownerOnline)` | `:443` | 全局推进，返回变化快照 |
| `pause` / `resume` | `:465 / :478` | 退出/登录暂停恢复 |
| `pauseAll(now, ownerOnline)` | `:491` | 关服前结算并持久化为离线暂停 |
| `checkpoint()` | `:504` | 全部内存状态排入普通队列 |
| `maxFurnaces()` / `close()` | `:513 / :519` | 配置上限 / flush + close |
| enum `FurnaceTypeChange` / `UpgradeUpdate` | `:612 / :620` | 业务结果 |

私有：`firstOrCreate:529`、`ownedFurnaces:538`、`owned:546`、`requireOwned:554`、`requiresImmediateSave:560`、`canApplySlotLevels:576`、`emptyFrom:584`、`persistCriticalOrRestore:595`、`saveRejectedTypeChangeAdvance:605`。

### storage 包

- `FurnaceRepository`（24 行）：`loadAll:10`、`save:13`、`saveCritical:16`、`flush:19`、`close:23`。仅接收不可变 `FurnaceData`。
- `FurnacePersistenceException`（9 行）：RuntimeException，表示关键快照未获 DB 确认，调用方必须回滚。
- `SnapshotWriteQueue`（284 行，包私有）：合并普通快照 + 单线程串行关键快照。字段 `pending`、`confirmedRevisions`、`drainScheduled`、`accepting`、`asynchronousFailure`、`retryNotBeforeMillis :30-35`。
- `ItemStackCodec`（70 行）：`encode:20`、`decode:32`、`encodeList:42`、`decodeList:54`。
- `DoubleListCodec`（51 行）：`encode:19`、`decode:31`（额外输出槽经验）。
- `JdbcFurnaceDataMapper`（100 行）：`bind:18`、`read:58`，统一两后端 36 列绑定顺序与反序列化。
- `SqliteFurnaceRepository`（235 行）：UPSERT `:19-68`；`loadAll:97`、`save:118`、`saveCritical:124`、`flush:130`、`close:136`、`initializeSchema:144`、`createCurrentTable:164`、`saveNow:208`。
- `MySqlFurnaceRepository`（296 行）：`loadAll:123`、`save:146`、`saveCritical:152`、`flush:158`、`close:164`、`initializeSchema:172`、`saveNow:222`、`executeSave:229`（重试一次）、`usableConnection:244`、`openConnection:253`、`isConnectionFailure:272`、`buildJdbcUrl:278`。

### upgrade 包

`UpgradeTransactionService`（362 行）：`purchaseFurnace:70`、`switchType:89`、`upgrade:113`、`unlock:141`、`adminSetLevel:174`、`adminSetUnlock:205`、`inspect:233`、`providerAvailable:238`、`paid:243`、`Result:318`、`Status:346`；私有 `mapCharge:269`、`mapTypeChange:279`、`mapUpgradeUpdate:290`、`completelyEmpty:300`。

值对象：
- `FurnaceUpgradeType`：`INPUT_SLOT/FUEL_SLOT/OUTPUT_SLOT/FUEL_EFFICIENCY/SMELTING_SPEED`；`configKey:14`、`parse:19`。
- `FurnaceUnlockType`：`OFFLINE_SMELTING/AUTO_OUTPUT_DELIVERY/COMPLETION_NOTIFICATION`；`configKey:12`、`parse:17`。
- `PaymentProvider`：`VAULT/PLAYERPOINTS`；`parse:11`、`configKey:23`。
- `PaymentPrice`：record(provider, amount)；非负有限 + PlayerPoints 必须整数（`:9-17`）；`displayAmount:20`、`pointsAmount:25`。
- `UpgradeSettings`：`MIN_LEVEL=1/MAX_LEVEL=6:12-13`；四类价格深拷贝（`:21-37`）；`furnacePrice:40`、`typePrice:45`、`unlockPrice:50`、`upgradeLevel:55`、`fuelDurationMultiplier:62`、`smeltingSpeedMultiplier:69`；`UpgradeLevel(price, effectMultiplier):84`。

## 2. 业务事务边界（FurnaceService）

通用模式（`:117-123`）：持有熔炉监视器 → `engine.advance` → 领域变更 → 生成 `FurnaceData` → `save/saveCritical`。所有权校验 `owned/requireOwned`，客户端 UUID 不能直接进仓库。

- `getOrCreate`：`firstOrCreate`（`:529`）取序号最小者，无则 `purchase`；上限 0 无法创建抛 `IllegalStateException`。无经济逻辑。
- `purchase`：上限判断（`:92`）；用 `maxFurnaces+1` 布尔数组找最小空闲序号（`:95-107`）；创建后 `synchronized(created)` 先入内存再 `saveCritical`（`:109-112`）；失败 `remove(created.furnaceId)` 并重抛（`:113-116`）。
- `changeType`：归属校验 → 记录 before → `advance`；同类型 → 保存前置结算 → `SAME_TYPE`；`!isCompletelyEmpty()` → 保存前置结算 → `NOT_EMPTY`；否则 `changeType` + `persistCriticalOrRestore`。拒绝路径也落库（`saveRejectedTypeChangeAdvance:605`）。失败 `restoreData(before)`（含时间推进回滚）。
- `updateUpgrades`/`changeUpgrades`：before → advance → `canApplySlotLevels`（`:576`，`emptyFrom:584`）检查新等级起所有槽为空；不满足→若推进改变 revision 则普通 save，返回 `LOCKED_SLOT_NOT_EMPTY`；满足→`replaceUpgrades` + 关键写。注意 `updateUpgrades` 只对 `NOT_FOUND` 返回 empty，`LOCKED_SLOT_NOT_EMPTY` 仍返回 `Optional.of`。
- `settle`（`:218`）：`requireOwned`（找不到抛 `IllegalArgumentException`）→ 加锁推进 → changed 时普通 save。不阻塞 DB。
- `replaceInput`：槽位已解锁（IllegalArgumentException）→ before → advance → replaceInput → **再 advance 一次**（`:265-267`，取消旧配方）→ 关键写。失败回滚 `before`。
- `replaceFuel`：同上，但只在变更前 advance 一次（`:309-312`），替换燃料不立即点燃。
- `extractOutput`：校验槽位 → before → advance → `extractOutput`；成功→关键写；空且推进变化→普通 save。
- `forfeitDisplayedItem`：before → 扣除；`forfeited>0` 才关键写。
- `advanceAll`：离线且 paused 跳过（`:447`）；逐座加锁，仅 `requiresImmediateSave`（`:560`，物品/cycle/settledCycle/批次变化）才普通 save；返回变化快照。
- `pause`/`resume`：advance(now,false/true)，有变化才普通 save。
- `pauseAll`：先按真实在线 advance(now,true)，再 advance(now,false)，无条件普通 save（`:491-501`），用于 onDisable。
- `checkpoint`：逐座加锁 + 普通 save，不阻塞（`:504-510`）。

退款/补偿（`upgrade/UpgradeTransactionService.paid:243-266`）：`charge` 非 SUCCESS 直接映射失败；成功执行 mutation，返回非 SUCCESS → `receipt.refund`；抛 RuntimeException（含 `FurnacePersistenceException`）→ refund + WARNING，返回 `PERSISTENCE_FAILED`。`Receipt.refund`（`economy/PaymentService` `:121-137`）用 `refunded` 标志保证只退一次。上层用 `synchronized(payments.lock(ownerId))` 包住「校验→扣款→DB 提交→退款」。

## 3. 存储设计

### SnapshotWriteQueue（单写队列）

- 单线程执行器：`ThreadPoolExecutor(1,1,…ArrayBlockingQueue(capacity)…AbortPolicy)`（`:48-60`）。`DEFAULT_CAPACITY=256`（`:23`），由 `database.write_queue_capacity` 配置（最小 1）。
- 合并：`save` 用 `pending.merge(furnaceId, snapshot, newerSnapshot)` 保留 revision 更大者，并只 CAS 排入一个 `drainPending`（`:64-72`）。
- revision 保护：`confirmedRevisions` 记已确认最高 revision；`isAlreadyConfirmed`（`:252`）短路；`markConfirmed`（`:257`）取 max。
- 关键写入 `saveCritical`（`:75`）：先检查熔断，再 `runAndWait`：丢弃 pending 中该炉 `revision <= snapshot` 的陈旧项（`:83-85`），未确认则写 + markConfirmed；成功后 markRecovered。迟到旧普通快照不覆盖关键新状态。
- `flush`（`:98-109`）：清 pending 后串行写全部传入快照，不检查已确认。
- 熔断：`recordFailure`（`:225`）设 `retryNotBefore = now + 5000ms`；冷却期内 `saveCritical` 直接抛，`scheduleDrain` 跳过。
- 容量/拒绝：AbortPolicy；`runAndWait` 捕获 `RejectedExecutionException` → recordFailure + 抛异常。
- 中断：`runAndWait` 吞 `InterruptedException` 继续等待确定结果，最后恢复中断标志（`:201-221`）。
- 关闭：停止接收、shutdown、最多等 30s 告警（`:112-122`）。

### SQLite（SqliteFurnaceRepository）

- `Class.forName("org.sqlite.JDBC")` + `jdbc:sqlite:<绝对路径>`（`:85-86`）。
- PRAGMA `journal_mode=WAL`、`synchronous=NORMAL`（`:147-148`）；`PRAGMA user_version=1`（`:158`，只写不读）。
- 表 `virtual_furnaces`（`:164-205`）36 列；索引（`:150-157`）`UNIQUE(owner_id, furnace_index)` + `INDEX(owner_id)`。
- `saveNow` 在 `synchronized(databaseLock)` 内 UPSERT（`:208-215`）。
- `loadAll` 单条损坏记 SEVERE 并跳过（`:97-114`）。

### MySQL（MySqlFurnaceRepository）

- 单连接、无连接池（`connection:76`，`databaseLock:75`）。
- 建表 InnoDB/utf8mb4；`CHAR(36)` 主键、`LONGBLOB` 物品、`BIGINT` 计时、`BOOLEAN` 能力；同一组索引（`:175-216`）。
- 重连：`usableConnection`（`:244`）在 null/closed/`!isValid(2)` 时关旧重开；`executeSave` 对 SQLState `08` 开头错误重试一次。
- URL 校验 `buildJdbcUrl`（`:278`）：拒绝空 host、端口越界、库名含 `/\\?#`，自动补 `?`。
- 默认参数 `sslMode=VERIFY_IDENTITY&serverTimezone=UTC&…&connectTimeout=3000&socketTimeout=5000`。

### 编解码

- `ItemStackCodec`：单物品 `BukkitObjectOutputStream.writeObject`；null/amount≤0 → null（DB NULL）。列表 `[int size][object…]`，`decodeList` 拒绝 `size<0||size>5`。
- `DoubleListCodec`：`[int size][double…]`，拒绝 `size<0||size>5`、非有限或负值。
- `FurnaceData` 把额外列表补齐到固定 5 位。
- `JdbcFurnaceDataMapper` 统一 36 列；新增字段必须同时改 mapper + 两种建表 + 两个 UPSERT。

### 表结构与索引

| 项 | SQLite | MySQL |
| --- | --- | --- |
| 主键 | `furnace_id TEXT PRIMARY KEY` | `furnace_id CHAR(36) PRIMARY KEY` |
| 唯一索引 | `(owner_id, furnace_index)` | 同左 |
| 普通索引 | `(owner_id)` | 同左 |
| UPSERT | `ON CONFLICT(furnace_id) DO UPDATE` | `ON DUPLICATE KEY UPDATE …=VALUES(...)` |
| 结构版本 | `PRAGMA user_version=1` | 无 |
| 列数 | 36 | 36 |

## 4. 关键设计决策及原因

1. 单线程执行器：所有 JDBC 写同线程串行，保证关键写排在旧普通写之后，且单连接不被并发使用。
2. `save` vs `saveCritical`：前者合并异步；后者串行阻塞、失败即抛，让 service 在释放炉锁前回滚、让 upgrade 退款。
3. 迟到旧 revision 不覆盖：三层保护（newerSnapshot 合并、isAlreadyConfirmed、saveCritical 清理陈旧 pending）。
4. MySQL 重连重试一次：区分连接类错误与语义错误，`isValid(2)` 处理空闲超时；只重试一次避免长延迟占主线程。
5. 队列容量 256 主要约束等待确认的关键任务；AbortPolicy 让过载时关键事务快速明确失败。
6. 回滚是整体 `FurnaceData` 恢复（含推进结果），确保 DB 与内存一致。
7. 启动不补算未知停机：未解锁离线熔炼置 `PAUSED_OFFLINE`。

## 5. 踩过的坑 / 注意事项

1. 推进必须在事务内且持有炉锁（测试 `FurnaceServiceTest#saveSubmissionRemainsInsidePerFurnaceTransaction:232`）。
2. 拒绝操作也要保存前置结算，否则丢失 advance 产物（`FurnaceServiceTest:194`）。
3. `replaceInput` 变更后二次推进、`replaceFuel` 不推进。
4. `advanceAll` 只对物品/批次变化即时落库；纯计时仅 checkpoint（默认 30s）落库，强杀可能回退。
5. 购买失败不能留内存（`:113-116`）。
6. 关键失败恢复必须覆盖全部字段。
7. 代管操作不能误判在线：传所有者真实在线状态的 5/6 参重载。
8. 完成通知幂等靠持久化（构造 `revision+1` 且 `notifiedBatchCycle=completedBatchCycle` 后 `saveCritical`）。
9. 编解码上限硬编码 5；DB 中出现更大值/损坏字节会抛异常，`loadAll` 记录并跳过整条。
10. 队列满载时 `flush` 强制覆盖清空 pending；`save` 在熔断冷却期被静默丢弃（数据仍在 pending）。
11. `saveCritical` 冷却期内快速失败，不会先尝试网络超时。
12. 关闭顺序 `FurnaceService.close` 先 flush 再 close；`KaFurnacePlugin.onDisable` 先 pauseAll 再 close。
13. `updateUpgrades` 对 `LOCKED_SLOT_NOT_EMPTY` 返回 `Optional.of`（非 empty），要区分用 `changeUpgrades`。
14. MySQL 库名限制 `/\\?#`；host 只 trim。
15. `MySqlFurnaceRepositoryIntegrationTest` 未提供 `KAFURNACE_MYSQL_TEST_*` 时被 Assumptions 跳过，不等于验证通过。

## 6. 已知限制

- 单连接、无连接池；关键失败仅短熔断，无持续退避/离线写缓存。
- 不支持多实例（无分布式锁/乐观并发）。
- 无事件日志/自动备份/单炉回滚/损坏修复命令。
- SQLite↔MySQL 无自动搬迁，须停服人工处理。
- 无结构迁移：SQLite `PRAGMA user_version=1` 不读取；`CREATE TABLE IF NOT EXISTS` 不补旧表列；MySQL 不承担旧表迁移。后续加字段须自行写迁移。
- 经济退款也可能失败，只记 SEVERE，需人工补偿。
- 文档不一致：`MySqlFurnaceRepositoryTest` Javadoc「37 列」vs 实际断言 36。

## 7. 对外接口契约

- `storage` ← `service`：只接收不可变 `FurnaceData`；`loadAll` 仅启动期；`saveCritical` 阻塞、调用方须持锁并异常回滚；关键失败以 `FurnacePersistenceException` 表达。
- `service` ← 上层：只返回 `FurnaceSnapshot`；强制 `ownerId + furnaceId` 归属校验；代管必须传真实在线状态重载；`advanceAll` 每 5 tick、`checkpoint` 每 checkpoint-seconds，禁用时 `pauseAll` + `close`。
- `upgrade` ← 上层：`UpgradeTransactionService` 是唯一收费入口；权限上限在扣款前判定。
- `furnace` ← `service`：`advance/rebaseAsOffline` 返回是否变化；`markChanged` 仅事务内调用。
- `economy` ← `upgrade`：`PaymentService.charge` 返回 `ChargeResult(status,receipt)`；`Receipt.refund` 幂等；`lock(UUID)` 单玩家串行锁。

**接手建议**：先读 `FurnaceService` + `SnapshotWriteQueue` 理解「对象锁 + 单写线程 + revision」。新增字段要同时改 `FurnaceData`、`JdbcFurnaceDataMapper.bind/read`、SQLite/MySQL 建表与 UPSERT、两个测试，并考虑 `PRAGMA user_version` 迁移。
