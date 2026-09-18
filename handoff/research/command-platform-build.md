# 调研报告：命令 / 平台调度 / 入口 / 构建资源 / 测试

> 范围：`command/`、`platform/`、`src/folia/`、`KaFurnacePlugin`、`build.gradle.kts`、`src/main/resources/`、`src/test/`。源码无 TODO/FIXME/HACK。

## 1. 命令系统 KaFurnaceCommand（542 行）

### 子命令分派 `onCommand:65-80`
无参数→`openMain`；`help/open/reload/lang/ui/admin` 六个子命令，其余 `command.unknown`。命令注册权限 `kafurnace.use`（没有该权限连 help/lang 都无法执行，与帮助文本不完全对应）。

| 子命令 | 参数 | 权限 | 行为 |
|---|---|---|---|
| （无） | 无 | `kafurnace.use` | `openMain:83-89`，经 `menuPlayer` 校验 |
| `help` | 无 | 无 | `:202-219`，按权限逐行过滤 |
| `open` | `<1-10>` | 无（登录玩家） | `:92-107`，序号严格 1..10，仅开自己 |
| `reload` | 无 | `kafurnace.admin` | `:170-177`，`reloadRuntime()` |
| `lang` | 可选 locale | 查看无需，设置需 admin | `:180-199` |
| `ui` | `<zh_CN\|en_US>` | `kafurnace.admin` | `:138-167`，只补缺失模板不覆盖 |
| `admin` | 见下 | 细分 | `:222-295` |

### UI 初始化守卫
- `menuPlayer:110-124`：须 Player 且 `isUiInstalled()`；未安装时 admin 收到点击 `/kf ui zh_CN|en_US` 提示，非 admin 收到 waiting-admin。
- `installUi:138-167`：首次走 `setLanguage(locale)`，否则 `reloadRuntime()`；成功后自动打开主菜单。`LOCALES` 硬编码 zh_CN/en_US（`:30`）。

### 管理员子命令
- 代开：`/kf admin <玩家名|UUID> <1-10> open`（4 参），权限 `kafurnace.admin.furnace.open`，走 `navigation.openFurnace(viewer,ownerId,index)`（`:267-295`）。
- 状态读改：`/kf admin furnace <玩家|UUID> <1-10> <get|set|reset>`；`get` 5 参/`...view`，`set` 7 参/`...modify`，`reset` 6 参/`...modify`。`get` 输出五类等级+三类解锁（`:309-329`）；set/reset 走无扣款事务（`:343-362`）。
- `resolvePlayerId:388-399`：先 UUID 再遍历 `Bukkit.getOfflinePlayers()` 按名匹配（O(n)，仅已知玩家）。
- `upgrades==null` 时 admin furnace 不可用（`:227`）。

### 权限辅助
- `requireAdmin:424-430` 仅认 `kafurnace.admin`。
- `requirePermission:433-444` 认细分权限或 `kafurnace.admin`。总权限是三个细分的超集。

### Tab 补全 `onTabComplete:448-536`
第 1 位 always help/lang/open，admin 加 reload/ui，细分权限加 admin；open 第 2 位 1..10；lang/ui 第 2 位仅 admin 补 locale；admin 后续按权限补 furnace/玩家名、get/set/reset、属性键、1..6 或 true/false。`match:539-541` 大小写不敏感前缀。

## 2. 平台调度

### KaFurnaceScheduler（147 行）
- 平台检测（`:131-146`）：`Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false, cl)` 判断 Folia；命中后反射加载 `FOLIA_ADAPTER_CLASS`；失败抛 IllegalStateException，未命中返回 null 走 Bukkit。
- `isFolia():27-29`；四个入口：`runGlobalTimer:32-40`、`runGlobal:43-54`（Bukkit 主线程内联返回 NOOP）、`runPlayer(Player,...):57-81`、`runPlayer(UUID,...):84-93`、`runPlayerTimer:96-123`。
- `isPlayerThread:126-128`：Folia 用 `isOwnedByCurrentRegion`，否则 `Bukkit.isPrimaryThread()`。

### 契约与句柄
- `FoliaSchedulerAdapter`（29 行接口）：隔离 Folia API 类型，共享源码只引用该接口。
- `TaskHandle`（25 行）：AtomicBoolean 幂等 cancel；`NOOP`。

### Folia 实现（`src/folia/java`，98 行）
- `isPlayerThread` → `Bukkit.isOwnedByCurrentRegion(player):13-15`。
- `runGlobal*` → `GlobalRegionScheduler.runAtFixedRate/run:19-42`。
- `runPlayer*` → `player.getScheduler().run/runAtFixedRate`，捕获 `IllegalPluginAccessException` 调 retired 返回 NOOP（`:46-83`）。
- `handle:85-97`：task 为 null 返回 NOOP；`handle(task,retired)` 在 task 为 null 时补调 retired。

### 禁止在全局任务调用
`Player#getOpenInventory`、`Inventory#setItem`、`Player#closeInventory`、`Player#giveExp`、世界掉落物 API。这些只能在玩家实体任务或玩家库存事件中。插件不访问世界方块，不需要 RegionScheduler。`closeMenusForDisable:423-440`：Folia 只 `discardAllForDisable()`，非 Folia 才 `closeAll()`。

## 3. 插件入口 KaFurnacePlugin（482 行）

### onLoad `:72-93`
`saveDefaultConfig` → MessageService 初始化 → `ConfigUpdateService.updateIfNeeded()`（有旧版则 reloadConfig+messages.initialize）→ UpgradeConfigService 初始化 → 创建 `libraries` 目录（服务端根 `libraries/`）→ `BukkitLibraryManager`（Maven Central + 阿里云）→ 校验 database.type → Libby 加载 JDBC（校验硬编码 SHA-256，`:46-49`、`:337-352`）。不创建 scheduler，不打开数据库。

### onEnable `:97-184`
1. `new KaFurnaceScheduler(this)`（平台检测）`:103`。
2. 填充 `onlineOwners` UUID 集合。
3. `BukkitFurnaceRecipeResolver` + `VanillaFuelRegistry`。
4. `configuredDatabaseType()` + `createRepository()`（先建仓库）。
5. `FurnaceEngine`（max-settlements 下限 1）→ `FurnaceService` → `UpgradeTransactionService(PaymentService)` `:112-126`。
6. `furnaces.advanceAll(loadedAt, onlineOwners::contains)` 首次追赶。
7. `UiVariableFormatter` → `initializePlaceholderApi` → `uiConfigs.loadBundle()`。
8. 构建 `FurnaceInventoryController` 与 `FurnaceNavigationController`，`inventories.setUpgradeOpener(navigation::openUpgrade)`。
9. 注册 `FurnaceListener`；绑定命令 executor/tabCompleter。
10. `scheduleEngine()` + `scheduleCheckpoint()`。
- 异常 → `cleanupFailedEnable(repository)` 后抛出；启动不创建 `plugins/KaFurnace/ui`。

### onDisable `:188-210`
取消 engineTask → 取消 checkpointTask → 注销 PAPI → `closeMenusForDisable()` → `furnaces.pauseAll(...)` → `furnaces.close()` → `clearRuntimeReferences()`。各步骤独立 try/catch。

### 运行时重载与调度
- `reloadRuntime:238-272`：reloadConfig → messages.initialize → 重算初始炉数 → upgradeConfigs.reload → 数据库类型变更仅告警（须重启）→ 重建渲染器 → `updateInitialFurnaceCount` → 更新 PAPI formatter → 重建 engine/checkpoint 任务。
- `scheduleEngine:275-291`：engine-interval-ticks（默认 5）周期，`System.currentTimeMillis()` 推进，advanceAll 后刷新库存并 `processOnlineAbilities`。
- `scheduleCheckpoint:294-301`：checkpoint-seconds（默认 30）×20 ticks。
- 校验：`configuredDatabaseType:311-318` 仅 sqlite/mysql；`configuredInitialFurnaceCount:321-334` 严格 0..10；SQLite 路径必须落在数据目录内（`:414-419`）。

## 4. 构建与资源

### build.gradle.kts（100 行）
- 插件 java + `com.gradleup.shadow` 8.3.0；`group=org.katacr`，`version=1.0.1`。
- 仓库：阿里云 central、Maven Central、libby、Spigot snapshots、papermc、placeholderapi。
- folia sourceSet（`:28-32`）：`src/folia/java`，classpath 叠加 main output，compileClasspath 强制 TargetJvmVersion=17（`:34-36`）。
- 依赖：`spigot-api:1.16.5`（compileOnly+test，可用 `-PspigotApiLocal`）、`net.byteflux:libby-bukkit:1.3.0`（implementation，会被重定位）、`placeholderapi:2.11.6`/`sqlite-jdbc:3.42.0.0`/`mysql-connector-j:8.4.0`（compileOnly）；测试 JUnit BOM 5.11.4 + jupiter，testRuntimeOnly sqlite-jdbc/commons-lang/guava/gson/bungeecord-chat/snakeyaml；folia 追加 `paper-api:1.20.1`。
- Java 16：source/target 16，所有 JavaCompile `options.release=16`、UTF-8。
- `processResources` 向 plugin.yml 注入 version；`test` useJUnitPlatform；`shadowJar` dependsOn folia classes、`from(folia.output)`、mergeServiceFiles、`relocate("net.byteflux","org.katacr.kafurnace.libs.libby")`、文件名 `KaFurnace-${version}.jar`；`build` 依赖 shadowJar。
- 关键：`./gradlew test` 不编译 folia sourceSet，只有 `shadowJar`/`build` 会编译打包 Folia 适配器。
- 产物：`/home/Plugins/KaFurnace/build/libs/KaFurnace-*.jar`。
- `settings.gradle.kts` 用阿里云/Portal/Maven Central，`rootProject.name="KaFurnace"`；`gradle.properties` `-Xmx1G`、UTF-8、parallel=true；wrapper Gradle 8.14.3（腾讯云镜像 + SHA-256）。

### plugin.yml（179 行）
- `api-version: '1.16'`、`folia-supported: true`、softdepend `PlaceholderAPI/Vault/PlayerPoints/ItemsAdder/Oraxen/CraftEngine`。
- 命令 `kafurnace` 别名 `kf`，权限 `kafurnace.use`。
- 权限：use（true）；`limit.furnaces.1..10`（10 个，false）；`limit.upgrade.<prop>.1..6`，prop=input_slot/fuel_slot/output_slot/fuel_efficiency/smelting_speed（30 个，false）；`unlock.offline_smelting/auto_output_delivery/completion_notification`（true）；`type.furnace/blast_furnace/smoker`（true）；`admin`（op，children 三项）；`admin.furnace.view/modify/open`（op）。
- 结构与 `ReleaseResourceContractTest` 强绑定。

### config.yml（44 行）
`config-version:3`；节：language、initial-furnace-count、engine-interval-ticks、checkpoint-seconds、max-settlements-per-advance、database（write_queue_capacity/type/sqlite.file_name/mysql.*）、time_format、countdown_format.{day,hour,minute,second}。

### upgrades.yml（172 行）
`config-version:2`；节：`furnace_purchase.prices.1..10`、`type_switch.{furnace,blast_furnace,smoker}`、`unlocks.{offline_smelting,auto_output_delivery,completion_notification}`、`upgrades.{input_slot,fuel_slot,output_slot,fuel_efficiency,smelting_speed}.levels.2..6`（效率/速度带 `burn_duration_multiplier`/`speed_multiplier`，1 级免费默认不配置）。

### lang/ 与 templates/
- `lang/zh_CN.yml`、`lang/en_US.yml` 各 108 行；节：inventory、variables、command、plugin、config-update。
- `templates/{zh_CN,en_US}/{main,furnace,upgrade}.yml`，带 `ui-version` 与 `template-locale`。
  - main.yml：`# f b T`，含 empty-display 与 actions。
  - furnace.yml：`# i f o L S C P B`，dynamic level/state/completed/cook/burn，state-materials idle/running/paused_offline/blocked_output。
  - upgrade.yml：`r # = n b s i f o e v l a c`。
- 运行时外部路径 `plugins/KaFurnace/ui/{main,furnace,upgrade}.yml`。
- `META-INF/licenses/libby-LICENSE.txt`。

## 5. 测试覆盖（29 文件，JUnit 5）

| 测试类 | @Test 数 | 覆盖点 |
|---|---|---|
| `furnace/FurnaceEngineTest` | 16 | 绝对时间追赶、时间回退保护、物品守恒、离线暂停、经验拆分、结算上限、按类型选配方 |
| `service/FurnaceServiceTest` | 18 | 多炉所有权、类型切换需空炉、初始炉数、关键失败恢复、槽位升级参与熔炼、速度/效率只作用新轮次、通知只领一次 |
| `render/ChestFurnaceLayoutTest` | 15 | Layout 校验、槽位保留、外部物品前缀、state/progress 材质 |
| `inventory/InventoryTransferTest` | 6 | 左右键放置、半堆、上限、交换、拒绝项不改事务 |
| `render/UiVariableFormatterTest` | 6 | 标量本地化、倒计时、零单位省略、时间格式 |
| `config/ConfigUpdateServiceTest` | 5 | v2→v3、只恢复存在键、丢弃旧标量、UI 补键 |
| `render/UiTextResolverTest` | 5 | 变量→PAPI→颜色顺序、无玩家跳过 PAPI、字形保留 |
| `inventory/FurnaceInventorySessionTest` | 5 | 会话解析、包装库存、viewer/owner 分离、取消事件仍分发 |
| `config/FurnaceUiConfigServiceTest` | 4 | 安装检查不建目录、三菜单安装、补缺失不覆盖、资源缺失不落盘 |
| `config/UpgradeConfigServiceTest` | 4 | 解析内置矩阵、拒绝小数/递减、补首炉价格 |
| `papi/FurnacePlaceholderResolverTest` | 4 | 首炉变量、非法索引、未购买默认值、raw 别名 |
| `upgrade/UpgradeTransactionServiceTest` | 4 | 关键写失败退款、重复解锁、首炉收费、权限先于扣款 |
| `storage/SnapshotWriteQueueTest` | 4 | 按炉合并、旧快照不覆盖关键 revision、熔断恢复、队列满拒绝 |
| `permission/FurnacePermissionServiceTest` | 3 | 取最高数值权限、解锁/类型独立、管理员绕过 |
| `i18n/MessageServiceTest` | 3 | 补键、补空节、替换版本变量 |
| `config/ReleaseResourceContractTest` | 3 | 发布配置版本/默认值、plugin.yml 命令与权限、双语叶子键一致 |
| `storage/SqliteFurnaceRepositoryTest` | 3 | 快照往返、schema、同 owner 多炉 |
| `storage/MySqlFurnaceRepositoryTest` | 3 | URL 归一化、非法坐标拒绝、UPSERT 契约 |
| `command/KaFurnaceCommandTest` | 2 | 帮助权限过滤、Tab 补全隔离 |
| `economy/PaymentServiceTest` | 2 | 收据只退一次、不可用/余额不足拒绝 |
| `fuel/VanillaFuelRegistryTest` | 2 | 覆盖服务端燃料、木质时长 |
| `inventory/FurnaceNavigationControllerTest` | 2 | 购买/切换类型、初始炉数遵守 0 与权限 |
| `render/FurnaceUiVariablesTest` | 2 | 时间/进度/预计完成、不可用估算显示空 |
| `render/NavigationUiLayoutTest` | 2 | 主菜单 10 炉位、升级菜单含全部烹饪类型 |
| `inventory/InventoryReconciliationTest` | 3 | 未授权改写补偿、顶部槽移动抵消、前台推进对比最后渲染 |
| `inventory/UiActionExecutorTest` | 1 | close 与玩家命令按序 |
| `platform/KaFurnaceSchedulerTest` | 1 | Spigot 不提前解析 Folia 适配器 |
| `platform/TaskHandleTest` | 1 | 取消幂等 |
| `storage/MySqlFurnaceRepositoryIntegrationTest` | 1 | 真库往返，默认跳过（需 `KAFURNACE_MYSQL_TEST_*`） |

- 运行：`cd /home/Plugins/KaFurnace && bash ./gradlew clean test shadowJar`。
- `test/BukkitTestBootstrap.java` 安装 headless Bukkit。

## 6. 关键决策、坑、限制

### 关键决策
1. Folia 隔离靠 sourceSet + 反射：共享源码只依赖 `FoliaSchedulerAdapter` 接口，Folia 实现放 `src/folia/java`，shadowJar 合并，仅在检测到 RegionizedServer 后反射实例化。
2. 绝对时间引擎用墙上时钟。
3. 不可变快照作为公共边界。
4. 普通写与关键写分离。
5. UI 不写盘（启动不建 ui 目录）。
6. 配置版本化 + 增量补键。
7. Java 16 字节码 + Folia 类 JVM target 17。
8. Libby 运行时下载 JDBC（校验 SHA-256，库落服务端根 libraries/）。

### 坑
- `runPlayerTimer` 在 Spigot 分支不判在线、不触发 retired，与 `runPlayer` 不同。
- `runGlobal` 在主线程会内联执行，不能假定异步。
- 数据库类型/连接参数变更不热生效，必须完整重启。
- 主命令权限 `kafurnace.use` 会拦截 help/lang。
- admin 子命令靠参数个数区分（get=5/reset=6/set=7），易因空格/补全错位落到 usage。
- `resolvePlayerId` 只匹配 UUID 或已知玩家名，有线性开销。
- 权限节点手工维护且数量大（10+30+6），新增需同步 plugin.yml + PermissionService + ReleaseResourceContractTest。
- 语言硬编码 zh_CN/en_US 三处：`KaFurnaceCommand.LOCALES`、`KaFurnacePlugin.setLanguage`、`templates/`。
- `test` 不编译 folia sourceSet，CI 只跑 test 不会发现 Folia 编译错误。
- Gradle 8.14.3 弃用警告。

### 已知限制
- 自动化测试不替代真实服务端 + 经济/菜单插件组合验证。
- 经济退款再失败只能人工补偿。
- MySQL 单连接、只重试一次；不支持连接池/离线写缓存/多实例；无 SQLite↔MySQL 自动迁移。
- 崩溃窗口内未落库进度可能回退；无事件日志/自动备份/单炉回滚。
- 配方仅启用时索引，运行中增改需完整重启。
- `cook_all_*` 等为展示估算。
- 速度/效率只影响新轮次/新燃料。
- 箱子 UI 只实现左右键与 Shift。
- 类型切换要求全空且燃料耗尽。
- 正式服不建议 Bukkit `/reload`；`/kf reload` 不切换数据库连接。

### 接手入口
- 平台/调度改动先看架构文档第 5、6 节，再对照 platform 三类与 `closeMenusForDisable`。
- 命令/权限改动同步：`KaFurnaceCommand.java`、`FurnacePermissionService.java`、`plugin.yml`、`lang/{zh_CN,en_US}.yml`、`ReleaseResourceContractTest.java`。
- 资源/构建改动同步：`build.gradle.kts`、`src/folia/`、`src/main/resources/`、`docs/` 与 `docs-en/`。
