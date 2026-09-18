# KaFurnace 总体架构交接

> 最后更新：2026-09-19
> 交接状态：首份基线。详细代码级调研见 `handoff/research/`。

## 1. 项目定位

KaFurnace 是箱子 GUI 的**个人虚拟熔炉**插件：原料/燃料/产物完全保存在插件虚拟状态与 SQLite/MySQL 中，不绑定世界方块。支持普通熔炉、高炉、烟熏炉；每玩家最多 10 座；五类 `1..6` 级升级 + 三类永久能力。

- 版本：`1.0.2`（`build.gradle.kts:9`）
- 主类：`org.katacr.kafurnace.KaFurnacePlugin`（`src/main/resources/plugin.yml:3`）
- 构建基线：Spigot/Paper 1.16.5、Java 16 字节码（`--release 16`）
- 平台：Spigot/Paper + Folia（`folia-supported: true`），无 NMS/ProtocolLib
- 软依赖：PlaceholderAPI、Vault、PlayerPoints、ItemsAdder、Oraxen、CraftEngine

## 2. 技术栈与构建

| 项 | 值 |
| --- | --- |
| 构建 | Gradle 8.14.3 + Shadow 8.3.0（wrapper） |
| JDK | 构建需 JDK 17+，编译固定 `--release 16` |
| Folia 源集 | `src/folia/java`，compiler target 17，仅 shadowJar 编译打包 |
| 产物 | `build/libs/KaFurnace-*.jar` |
| JDBC | Libby 运行时下载 SQLite `3.42.0.0` / MySQL `8.4.0`，校验 SHA-256，落服务端根 `libraries/` |
| 命令 | `cd /home/plugins/KaFurnace && bash ./gradlew clean test shadowJar` |

关键点：`./gradlew test` **不会编译** `src/folia/java`；只跑 test 发现不了 Folia 适配器的编译错误。详见 `command-platform.md`。

## 3. 包结构

`src/main/java/org/katacr/kafurnace/`（111 个文件）：

| 包 | 职责 | 交接文件 |
| --- | --- | --- |
| `command` | `/kf` 全部子命令、Tab 补全、管理员操作 | command-platform.md |
| `config` | config.yml 版本升级、upgrades.yml、双语 UI 模板安装与补键 | config-integrations.md |
| `i18n` | 中英语言文件释放、补键、原子切换 | config-integrations.md |
| `furnace` | 类型/状态/不可变数据/配方燃料契约/绝对时间引擎 | smelting-engine.md |
| `recipe` | 三种 Bukkit 烹饪配方索引 | smelting-engine.md |
| `fuel` | 原版燃料与跨版本时长推导 | smelting-engine.md |
| `service` | 多炉所有权、业务事务、后台推进、持久化边界 | storage-transactions.md |
| `upgrade` | 价格/升级/解锁事务、经济补偿、权限判定 | storage-transactions.md |
| `storage` | SQLite/MySQL 单写队列、UPSERT、物品编解码 | storage-transactions.md |
| `inventory` | 三类 GUI 会话、事件拦截、物品守恒 | gui-render.md |
| `render` | Layout 校验、菜单渲染、变量解析 | gui-render.md |
| `permission` | 四组权限节点实时解析 | config-integrations.md |
| `economy` | Vault/PlayerPoints 网关、扣款与退款 | config-integrations.md |
| `integration` | ItemsAdder/Oraxen/CraftEngine 反射软桥 | config-integrations.md |
| `papi` | PlaceholderAPI 扩展与只读变量 | config-integrations.md |
| `platform` | Bukkit/Paper/Folia 调度隔离与任务句柄 | command-platform.md |

Folia 专用实现位于 `src/folia/java`；共享源码只引用 `FoliaSchedulerAdapter` 接口，不静态链接 Paper/Folia 类型。

## 4. 启动与关闭

### onLoad（`KaFurnacePlugin.java:72-93`）
`saveDefaultConfig` → `MessageService.initialize` → `ConfigUpdateService.updateIfNeeded`（更新则 reloadConfig + 再次 initialize）→ `UpgradeConfigService.initialize` → 建 `libraries` 目录 → Libby 加载 JDBC。不建 scheduler，不打开数据库。

### onEnable（`:97-184`）
平台检测 → onlineOwners → 索引配方/燃料 → 建仓库 → FurnaceEngine/FurnaceService/UpgradeTransactionService(PaymentService) → 首次 `advanceAll` 追赶 → UiVariableFormatter/PAPI/UI loadBundle → 控制器与渲染器（注入升级入口）→ 监听器与命令 → 引擎与检查点调度。异常触发 `cleanupFailedEnable`。**不创建 `plugins/KaFurnace/ui`**。

### onDisable（`:188-210`）
取消任务 → 注销 PAPI → 关菜单（Folia 只 discard）→ `pauseAll` → `furnaces.close()` → 清引用。

### 调度
- 引擎：`engine-interval-ticks`（默认 5）周期，`System.currentTimeMillis()` 墙钟推进（`:275-291`）。
- 检查点：`checkpoint-seconds`（默认 30）×20 ticks（`:294-301`）。

## 5. 关键不变量（改代码务必保持）

1. **时间单调**：`now < lastAdvancedAt` 必须忽略；熔炼用绝对毫秒而非 Tick。
2. **单炉对象锁**：「推进 → 领域变更 → 生成 FurnaceData → 持久化」在同一对象监视器内原子完成。
3. **不可变快照**：GUI/PAPI 只能消费 `FurnaceSnapshot`；物品访问器返回副本；不暴露 `VirtualFurnace`。
4. **只活动槽参与加工**：活动数量由升级等级决定，不由列表长度决定。
5. **在途轮次钉住**：热重载/升级不改写已开始轮次的时长与产物。
6. **关键事务阻塞确认**：物品所有权/购买/升级/炉型/通知认领走 `saveCritical`，失败回滚 `FurnaceData`。
7. **玩家线程约束**：`getOpenInventory`/`setItem`/`closeInventory`/`giveExp`/掉落物只在玩家实体任务或库存事件中。
8. **守恒基线 = 最后渲染**，不是最新快照。

## 6. 文档地图

| 文档 | 内容 |
| --- | --- |
| `README.md` | 面向用户/管理员的功能总览（最全） |
| `md/FURNACE_API_AND_ARCHITECTURE.md` | 架构、模块职责、公开契约、扩展约束 |
| `md/KNOWN_LIMITATIONS.md` | 已知限制与运维风险（权威） |
| `md/Virtual_Furnace_Design.md` | 设计文档 |
| `docs/`、`docs-en/` | 中英文用户文档（成对维护） |
| `changeLog/CHANGELOG_v1.0.1.md` | 1.0.1 变更 |
| `handoff/research/` | 本次代码级调研原始报告 |

## 7. 当前待办 / 待确认

- [ ] `.git` 是空目录，`git status` 报 not a repository。无版本历史，改动前需自行备份（或重建仓库）。
- [ ] 文档漂移：`md/FURNACE_API_AND_ARCHITECTURE.md` §6 称主菜单 Layout 必须 `f/u/b`，代码只要求 `f/b`，`u` 无点击处理、模板不含 `u`。需在文档或代码二选一修正。
- [ ] `MySqlFurnaceRepositoryTest` Javadoc 写「37 列」，实际断言 36 列，文档与断言不一致。
- [ ] `build/` 为空，本机尚未构建过。
- [ ] 项目规则要求改代码后同步 `docs/` 与 `docs-en/`；当前交接文档为新增，未改用户文档。
