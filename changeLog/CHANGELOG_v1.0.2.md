# KaFurnace v1.0.2 更新日志

## 版本信息

- **版本号**: 1.0.2
- **发布日期**: 待定

---

## 中文

### 跨服同步(可选)

- 新增 `cross-server.enabled` 配置，默认 `false`。多个子服共享同一数据库时可开启。
- 开启后插件不再在启动阶段加载全部玩家熔炉，改为：
  - 玩家登录/转入时按 `owner_id` 从数据库加载其全部熔炉；
  - 玩家退出/转出时在该玩家的异步线程写回并释放内存，不阻塞服务器主线程；
  - 后台推进与定时检查点只处理本服当前持有的玩家，避免旧内存快照覆盖其他子服的新数据；
  - 管理员查看/代管离线玩家时按可写方式加载，PlaceholderAPI 等只读访问则异步加载并缓存。
- 转服时使用同一数据库的玩家数据会交接给目标子服，解决“A 服放入材料后 B 服不同步”的问题。
- 修改 `cross-server.enabled` 后需完整重启服务器生效。

### 写入时机与崩溃可靠性

- 玩家退出：单服模式改为提交该玩家最新快照（异步），跨服模式在异步线程阻塞确认后再释放内存。
- 关闭虚拟熔炉界面：提交该玩家快照，缩短异常崩溃可能回退的时间窗口。
- 插件卸载/服务器关闭：仍使用阻塞写回，等待数据库确认。
- 普通物品放入/取出等所有权事务保持原有的阻塞关键写入，保证不刷物品、不丢物品。
- 同一玩家的多座熔炉写回合并为单个数据库事务，减少提交与磁盘同步次数。
- SQLite 同步级别由 `synchronous=NORMAL` 调整为 `synchronous=FULL`，降低主机断电时已确认数据丢失的风险（写入变慢）。

### 配置升级

- 主配置结构版本升级为 `4`。
- 新增 `cross-server.enabled` 配置节。
- 从 `1.0.1` 升级时，插件会先创建 `config_v3_backup_<时间戳>.yml`，再写入新版默认配置并保留兼容的用户键。

---

## English

### Cross-Server Sync (Optional)

- Added `cross-server.enabled`, default `false`, for multiple backend servers sharing one database.
- When enabled, KaFurnace no longer loads every player furnace at startup. Instead:
  - a player's furnaces are loaded by `owner_id` on join/transfer-in;
  - on quit/transfer-out the data is flushed on that player's asynchronous thread and released without blocking the server main thread;
  - background advancement and periodic checkpoints only touch players currently owned by this server, so stale in-memory snapshots cannot overwrite newer data from another backend;
  - admin viewing/managing offline players loads write-capable data, while read-only access such as PlaceholderAPI loads asynchronously and caches.
- Player data hand is handed over between backends through the shared database, fixing the case where material inserted on server A is not visible on server B.
- A full server restart is required after changing `cross-server.enabled`.

### Write Timing and Crash Reliability

- Quit: single-server mode now submits the player's latest snapshots (asynchronous); cross-server mode blocks for confirmation on an asynchronous thread before releasing memory.
- Closing a virtual furnace view: submits the player's snapshots, narrowing the rollback window after an abnormal crash.
- Plugin unload / server shutdown: still blocks until the database confirms.
- Ownership transactions such as inserting or extracting items keep their original blocking critical write, so items are neither duplicated nor lost.
- Writes for all furnaces of one player are merged into a single database transaction, reducing commits and disk syncs.
- SQLite sync level changed from `synchronous=NORMAL` to `synchronous=FULL` to reduce the risk of losing acknowledged data on host power loss (slower writes).

### Configuration Upgrade

- The main configuration schema is now version `4`.
- Added the `cross-server.enabled` section.
- When upgrading from `1.0.1`, KaFurnace first creates `config_v3_backup_<timestamp>.yml`, then writes the new defaults while preserving compatible user keys.

---

## Upgrade Guide

### Upgrading from 1.0.1 to 1.0.2

1. Stop the server and back up the KaFurnace data folder and database.
2. Replace the plugin JAR with `KaFurnace-1.0.2.jar`.
3. Fully restart the server. KaFurnace will back up and upgrade `config.yml` automatically.
4. Single-server deployments: keep `cross-server.enabled: false`; no further action is required.
5. Multi-server groups sharing one database: enable `cross-server.enabled: true` on every backend and fully restart; then verify data follows the player across servers.
6. Note that `synchronous=FULL` increases SQLite write latency; if the database is remote or slow, prefer MySQL for a network group.
