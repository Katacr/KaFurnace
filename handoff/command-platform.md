# 模块交接：命令 / 平台调度 / 入口 / 构建资源 / 测试

> 包：`command/`、`platform/`、`src/folia/`，以及 `KaFurnacePlugin`、构建与资源。详细报告见 `handoff/research/command-platform-build.md`。

## 现状

- `KaFurnaceCommand`（542 行）：`/kf` 子命令 `help/open/reload/lang/ui/admin` + Tab 补全。注册权限 `kafurnace.use`。
- `KaFurnaceScheduler`：平台检测（`RegionizedServer` 反射）+ 四个调度入口；Folia 实现独立放 `src/folia/java`。
- `FoliaSchedulerAdapter`（接口）+ `TaskHandle`（幂等 cancel / NOOP）。
- `KaFurnacePlugin`：onLoad/onEnable/onDisable、reloadRuntime、引擎与检查点调度。
- 资源：`plugin.yml`、`config.yml`、`upgrades.yml`、`lang/`、`templates/`。

## 命令与权限

| 命令 | 权限 | 说明 |
| --- | --- | --- |
| `/kf` | `kafurnace.use` | 主菜单 |
| `/kf open <1-10>` | `kafurnace.use` | 开自己的炉 |
| `/kf help` / `/kf lang` | `kafurnace.use` | 帮助 / 查看语言 |
| `/kf reload` | `kafurnace.admin` | 热重载 |
| `/kf lang <locale>` / `/kf ui <locale>` | `kafurnace.admin` | 切换消息语言 / 释放缺失 UI |
| `/kf admin <玩家\|UUID> <1-10> open` | `kafurnace.admin.furnace.open` | 代开 |
| `/kf admin furnace <玩家\|UUID> <1-10> get` | `...furnace.view` | 查看升级/解锁 |
| `/kf admin furnace ... set\|reset ...` | `...furnace.modify` | 强制设置/重置 |

注意：主命令权限会拦截 help/lang；admin 子命令靠参数个数区分（get=5 / reset=6 / set=7）。

## 平台调度

| 操作 | Spigot/Paper | Folia |
| --- | --- | --- |
| 引擎、检查点 | `BukkitScheduler.runTaskTimer` | `GlobalRegionScheduler.runAtFixedRate` |
| 单次玩家操作 | 主线程 | 玩家 `EntityScheduler.run` |
| 详细视图守恒 | 主线程周期任务 | 玩家 `EntityScheduler.runAtFixedRate` |
| 异步写回 | `BukkitScheduler.runTaskAsynchronously` | `AsyncScheduler.runNow` |

`KaFurnaceScheduler.runAsync`（v1.0.2 新增）用于跨服退出写回等不触碰 Bukkit 世界/库存的数据库操作，避免阻塞主线程。

禁止从全局任务调用：`getOpenInventory`、`Inventory#setItem`、`closeInventory`、`giveExp`、世界掉落物 API。

## 构建要点

- 当前版本 `1.0.2`（`build.gradle.kts:9`）。
- Java 16 `--release 16`；构建需 JDK 17+ 启动 Gradle（本机用 `/usr/lib/jvm/temurin-21-jdk-amd64`，JDK 25 不被 Gradle 8.14.3 支持）；Folia sourceSet 单独 compileClasspath 17。
- `net.byteflux:libby-bukkit` implementation 且重定位到 `org.katacr.kafurnace.libs.libby`。
- PAPI/SQLite/MySQL 均 compileOnly，不打入产物；运行期 Libby 下载 JDBC。
- `shadowJar` 才编译打包 Folia 适配器；`test` 不编译。
- 产物 `build/libs/KaFurnace-*.jar`。
- 本地无外网构建可用 `-PspigotApiLocal=<spigot jar 路径>`。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| Folia 隔离靠 sourceSet + 反射 | Spigot 1.16.5 不解析 Paper 类型也能加载同一 JAR |
| 绝对时间引擎 | 卡顿/离线追赶正确 |
| 不可变快照公共边界 | 跨线程安全 |
| 普通写/关键写分离 | 异步进度 + 阻塞确认 |
| UI 启动不写盘 | 避免生成半套/污染用户目录 |
| Libby 运行时下载驱动 | 减小产物、按类型加载 |

## 踩过的坑

- `runPlayerTimer` 在 Spigot 分支不判在线、不触发 retired（与 `runPlayer` 不对称）。
- `runGlobal` 在 Bukkit 主线程会内联执行，不能假定异步。
- 数据库类型/连接参数变更不热生效。
- 权限节点手工维护且数量大（10 + 30 + 6），新增需同步 `plugin.yml` + `FurnacePermissionService` + `ReleaseResourceContractTest`。
- 语言硬编码 zh_CN/en_US 三处。
- `resolvePlayerId` 只匹配 UUID 或服务端已知玩家名。

## 待办 / 关注

- [ ] `test` 任务不编译 folia sourceSet；CI 只跑 test 会漏掉 Folia 编译错误。建议 CI 跑 `build`/`shadowJar`。
- [ ] Gradle 8.14.3 弃用告警，升级 Gradle 9 前需定位。
- [ ] 主命令权限拦截 help/lang 的语义待确认（是否有意）。
- [ ] 新增语言易漏三处硬编码。
- [ ] `build/` 本机为空，尚未验证构建。

## 测试

共 29 文件（28 `*Test` + `BukkitTestBootstrap`），JUnit 5。全量命令：

```bash
cd /home/Plugins/KaFurnace && bash ./gradlew clean test shadowJar
```

`platform/KaFurnaceSchedulerTest` 验证 Spigot 类路径不提前解析 Folia 适配器。`MySqlFurnaceRepositoryIntegrationTest` 默认跳过。
