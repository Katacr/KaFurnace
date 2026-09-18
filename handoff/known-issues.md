# 已知问题与待办汇总

> 最后更新：2026-09-19。权威限制清单见 `md/KNOWN_LIMITATIONS.md`；本文件只做交接视角的汇总与优先级。

## 1. 仓库与工程状态

- [ ] `.git` 是**空目录**，`git status` 报 `not a repository`；无版本历史，改动前请自行备份或重建仓库。
- [ ] `build/` 为空，本机尚未构建；未验证 `gradlew` 能否成功。
- [ ] `./gradlew test` 不编译 `src/folia/java`，只跑 test 发现不了 Folia 适配器编译错误。CI 应跑 `shadowJar`/`build`。
- [ ] Gradle 8.14.3 存在弃用告警。

## 2. 文档漂移 / 不一致

- [ ] 架构文档 `md/FURNACE_API_AND_ARCHITECTURE.md` §6 称主菜单 Layout 必须提供 `f/u/b`，但代码只要求 `f/b`，`u` 无点击处理、内置模板不含 `u`。需二选一修正。
- [ ] `MySqlFurnaceRepositoryTest` Javadoc 写「完整 37 列」，实际断言 36 个占位符。以 36 为准。
- [ ] 项目规则要求改代码后同步 `docs/`（中）与 `docs-en/`（英）；本交接文档为新增，未改用户文档。

## 3. 功能与运维限制（摘自 KNOWN_LIMITATIONS，按影响排序）

### 数据安全 / 事务
- 崩溃窗口内未落库的进度、刚点燃燃料可能回退到最近确认快照；无事件日志/自动备份/单炉回滚/损坏修复命令。
- 无结构迁移机制：新增 DB 字段须手写迁移并同步 `FurnaceData`、`JdbcFurnaceDataMapper`、两处建表 + UPSERT、两个测试。
- 经济退款也可能失败，只记 SEVERE 审计，需人工补偿。
- SQLite↔MySQL 无自动搬迁；切换后端须停服人工处理。

### 平台 / 性能
- MySQL 单连接、无连接池、连接错误只重试一次；无离线写缓存与持续退避。
- 多实例共享数据库由 `cross-server.enabled` 支持（v1.0.2）：按玩家登录/退出加载与写回，无分布式锁，依赖“玩家同一时刻只在一个子服”；未开启时禁止多实例共享同一库。
- SQLite 已改为 `synchronous=FULL`，主机断电更安全但写入变慢；高延迟环境建议 MySQL。
- 配方仅在启用时索引，运行中由其他插件增删改配方需完整重启。
- `/kf reload` 不切换数据库连接与类型（须重启）。

### 语义 / 产品
- `cook_all_*`、`fuel_sufficient_for_all_input`、`*_finish_time` 仅为展示估算，**禁止**用于扣费/发奖/截止判断。
- 速度/燃料效率升级只影响之后开始的轮次或点燃的燃料，不重写在途时长。
- 类型切换要求全部虚拟槽为空且当前燃烧耗尽；已点燃长时燃料无取消/按残值返还。
- 权限「无任何数值节点 = 系统上限（10/6）」而非 1，容易误配。
- 箱子 UI 只实现普通左右键与 Shift；拖拽、数字键、双击、丢弃、配方书、漏斗、真实方块库存、死亡掉落均不支持。
- `DynamicType.COMPLETED`/`VARIABLES` 已解析但未做特殊渲染。
- 升级菜单不随引擎自动刷新。

### 集成
- 经济提供者需在目标服验证启用顺序、卸载、Folia 线程。
- ItemsAdder/Oraxen/CraftEngine 走反射，上游 API 签名变化会静默判为不可用；Oraxen 字形依赖其内部 Adventure 字段，版本升级易碎。
- 与自定义背包/堆叠/绑定物品/区域限制插件组合时存极端物品损失风险，需回归。
- PAPI 读取最近快照，可能落后一个 5 Tick 引擎周期。

## 4. 相关测试与验证

- 全量构建：`cd /home/Plugins/KaFurnace && bash ./gradlew clean test shadowJar`。
- `MySqlFurnaceRepositoryIntegrationTest` 默认跳过，需 `KAFURNACE_MYSQL_TEST_*` 环境变量；跳过不等于 MySQL 已验证。
- 自动化测试不替代真实 Spigot/Paper/Folia + 经济/菜单插件组合验证。

## 5. 修改时的同步清单

| 改动类型 | 需同步 |
| --- | --- |
| 新增/修改熔炼语义 | `FurnaceEngineTest`、`FurnaceService` 保存/回滚、`FurnaceUiVariables` 估算公式、`docs/`+`docs-en/` |
| 新增 DB 字段 | `FurnaceData`、`JdbcFurnaceDataMapper.bind/read`、SQLite/MySQL 建表与 UPSERT、相关测试、迁移 |
| 新增权限节点 | `plugin.yml`、`FurnacePermissionService`、`ReleaseResourceContractTest`、`docs/perm/permissions.md`+`docs-en` |
| 新增语言 | `KaFurnaceCommand.LOCALES`、`KaFurnacePlugin.setLanguage`、`templates/`、`lang/` 双语键一致 |
| 新增升级属性 | `FurnaceUpgradeType`、`FurnaceUpgradeState`、`upgrade/`、持久化列、UI、权限、文档 |
| 命令/权限改动 | `KaFurnaceCommand`、`plugin.yml`、`lang/*`、`ReleaseResourceContractTest` |
| 资源/构建改动 | `build.gradle.kts`、`src/folia/`、`src/main/resources/`、`docs/`+`docs-en/` |
