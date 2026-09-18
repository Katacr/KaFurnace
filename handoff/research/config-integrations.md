# 调研报告：配置 / i18n / 权限 / 经济 / 集成 / PAPI

> 范围：`config/`、`i18n/`、`permission/`、`economy/`、`integration/`、`papi/` 共 6 包 16 类。
> 总体结论：统一设计哲学——可选依赖用反射软桥接、配置更新「只补缺失键不覆盖用户值」、运行期状态用 volatile/不可变快照原子热切换、失败尽量降级。例外：`config.yml` 主配置升级（覆盖+备份+回写），`upgrades.yml` 校验失败会阻止插件启动（有意为之）。

## 1. 类职责与关键方法

### config 包
- `ConfigUpdateService`（`:15`）：`CURRENT_CONFIG_VERSION=3:16`、`VERSION_KEY="config-version":17`；`updateIfNeeded():29-68`、`extractUserValues():71-86`、`applySupportedUserValues():123-131`、`hasCompatibleType():134-148`、`restoreBackup():151-157`。
- `UpgradeConfigService`（`:24`，实现 `FurnaceUpgradeEffects`）：`RESOURCE_NAME="upgrades.yml":25`、`CURRENT_VERSION=2:26`；`initialize():39-47`、`reload():50-54`、`current():57-63`、`fuelDurationMultiplier():66-69`、`smeltingSpeedMultiplier():72-75`、`loadAndUpdate():78-103`、`mergeMissingValues():106-115`、`parse():118-156`、`readPrice():159-173`、`requiredDouble():176-185`、`configKey():188-190`。
- `FurnaceUiConfigService`（`:23`）：`SUPPORTED_LOCALES:24`、`MENU_FILES:25`；`loadBundle():37-59`、`isInstalled():62-72`、`install():75-117`、`loadMenu():120-163`、`mergeDefaultValues():194-204`、`copyMissingValues():207-216`、`ensureSectionsExist():219-235`、`configuredLocale():178-181`；`LoadedUi:243-249`、`InstallResult:252-253`。

### i18n 包
- `MessageService`（`:15`）：`FALLBACK_LOCALE="zh_CN":16`、`SUPPORTED_LOCALES:17`；volatile `languages:20`/`defaultLocale:21`；`initialize():29-49`、`get():52-67`、`replaceVersion():70-72`、`currentVersion():75-79`、`colored():82-84`、`loadLanguage():87-102`、`mergeMissingKeys():105-123`、`loadBundledFallback():164-177`。

### permission 包
- `FurnacePermissionService`（`:11`）：`ADMIN_PERMISSION="kafurnace.admin":12`；`maxFurnaces():15-26`、`maxUpgradeLevel():29-40`、`canUnlock():43-45`、`canSwitchType():48-50`、`allowed():53-57`、`highestGranted():60-73`（从最大值向下扫）。

### economy 包
- `PaymentGateway`（`:7`，接口）：`provider/available/balance/withdraw/refund`。
- `PaymentService`（`:15`）：64 个分段锁 `playerLocks:17`；`lock(UUID):73-75`；构造拒绝重复 provider `:29-31`；`available():39-42`、`charge():45-70`；`ChargeResult:78-86`、`ChargeStatus:89-94`（SUCCESS/PROVIDER_UNAVAILABLE/INSUFFICIENT_FUNDS/WITHDRAW_FAILED）；`Receipt.refund():121-137`（幂等）、`auditMessage():140-144`。
- `VaultPaymentGateway`（`:10`）：`available():19-21`、`balance():25-28`、`withdraw/refund→transact():43-51`、`economy():55-66`（ServicesManager）、`requireEconomy():69-75`。
- `PlayerPointsPaymentGateway`（`:11`）：`available():20-22`、`balance():26-29`、`invokeBoolean():44-52`（强制整数）、`api():55-65`。

### integration 包（纯静态）
- `ExternalItemAdapter`（`:12`）：`normalizeId():22-25`、`create():28-35`、`parseId():38-58`、`enabledPlugin():61-69`、`invokeSafely():72-78`；Provider ItemsAdder `:98-135`、Oraxen `:138-175`、CraftEngine `:178-225`。
- `ExternalTextAdapter`（`:14`）：`replace():44-47`（先 IA 后 Oraxen，CraftEngine 字形不处理）；`replaceItemsAdder():50-67`、`resolveItemsAdder():70-84`、`replaceOraxen():87-116`、`resolveOraxen():119-148`。

### papi 包
- `FurnacePlaceholderResolver`（`:18`，包私有）：`SUPPORTED_FIELDS:24-113`（约 90 个只读字段，彩色仅两个进度条 `:20-23`）；`resolve():161-201`、`formatValue():204-208`、`emptyValue():211-241`、`isBooleanField():244-252`、`updateVariableFormatter():156-158`。
- `KaFurnacePlaceholderExpansion`（`:11`）：`getIdentifier()="kafurnace":53-55`、`persist()=true:71-73`、`canRegister()=true:77-79`、`onRequest():83-89`。
- `PapiIntegration`（`:11`）：`register():39-54`、`textResolver():62-64`、`unregister():67-71`。

## 2. 配置更新流程

### ConfigUpdateService（config.yml）
`updateIfNeeded():29-68`：文件不存在/`oldVersion>=3` 跳过；`extractUserValues` 收集旧叶子标量/列表（跳过 config-version 与配置节）；先备份 `config_v<old>_backup_<timestamp>.yml`（`:89-103`，备份失败中止）；用 JAR 默认覆盖；`applySupportedUserValues` 只回写「新结构仍有该键 + 类型兼容」，再设 `config-version=3`；异常 `restoreBackup`。成功后 `onLoad` 立即 `reloadConfig` 并再次 `messages.initialize`（`KaFurnacePlugin.java:76-79`）。
- V2→V3 `countdown_format` 由标量变节，被 `hasCompatibleType` 拒绝回写（有意丢弃）。
- 被删除的旧键不会恢复。
- 备份不自动清理；只处理 config.yml。

### UpgradeConfigService（upgrades.yml）
- 首次 `saveResource` 后 `loadAndUpdate`（`:39-47`）。
- 合并 JAR 默认值的缺失叶子键，`config-version<2` 写 2，有变更才落盘。
- `parse()` 要求四类价格矩阵完整，缺失即 IllegalArgumentException → 包装为 IllegalStateException → **阻止插件启动**。
- 数值：provider 未知报错；price 非负有限；PlayerPoints 整数且 ≤ Integer.MAX_VALUE；倍率有限正且逐级非递减。
- 热重载：`reload()` 解析成功后替换 volatile `current`。
- 发布契约：`config-version:2`，必须含 `furnace_purchase.prices.1.price` 与 `upgrades.smelting_speed.levels.6.price`。

### FurnaceUiConfigService（ui/*.yml）
- 安装 `/kf ui <locale>`（`:75-117`）：校验 locale；先预读全部缺失模板到内存，再创建目录并写出。已有文件绝不覆盖。任一模板 JAR 缺失则整个安装失败且不建目录。
- `isInstalled` 只检查三份常规文件，不创建目录。
- 加载 `loadMenu`（`:120-163`）：用户文件的 `template-locale` 决定合并基线；合并补缺失叶子值 + 空节 + 推进 `ui-version`，有变更才落盘；解析失败回退同语言 JAR 模板。
- `configuredLocale()` 读主配置 `language`，非法回退 zh_CN。
- 写文件 `Files.copy(stream,target)` 未带 REPLACE_EXISTING（正常路径已跳过已存在，仅极小竞态）。

## 3. MessageService 语言机制

- `initialize():29-49` synchronized，对每个 locale：文件不存在 `saveResource`；存在则 `mergeMissingKeys` 只补不覆盖；失败 `loadBundledFallback` 直接读 JAR。构建完整 loaded map 后一次性 `languages = Map.copyOf(loaded)`，再设 `defaultLocale`；`get()` 先抓局部引用，不看到半加载表。
- 非法/不支持 language 回退 zh_CN 告警。
- `_raw` 约定本体在 `UiVariableFormatter.format()`：对原始值为 `true/false/vault/playerpoints`（大小写不敏感）的字段自动写入 `<key>_raw`。PAPI 侧 `_raw` 是显式白名单，空值路径剥离 `_raw` 再递归默认。
- 文档约定：显示用本地化值，条件/脚本判断用 `_raw`。

## 4. 权限 FurnacePermissionService

| 组 | 格式 | 范围 | 默认 |
|---|---|---|---|
| 数量 | `kafurnace.limit.furnaces.<n>` | 1..10 | 全 false |
| 等级 | `kafurnace.limit.upgrade.<configKey>.<n>` | 1..6 | 全 false |
| 解锁 | `kafurnace.unlock.<configKey>` | — | true |
| 炉型 | `kafurnace.type.<type>` | — | true |
| 管理 | `kafurnace.admin` | — | op |

- 实时读取，不缓存、不监听。
- 管理员或 subject==null：数量=10、等级=6、解锁/炉型放行。
- 普通玩家 `highestGranted` 从最大值向下扫；**无任何数值节点时回退系统上限（10/6），不是 1**。限制为 1 必须显式授予 `.1`。
- 降低权限不回退已购等级/已有熔炉。

## 5. 经济

- `charge():45-70` 顺序：取玩家分段锁 → provider 不可用返回 PROVIDER_UNAVAILABLE → 余额<amount 返回 INSUFFICIENT_FUNDS（等于余额允许）→ withdraw false 返回 WITHDRAW_FAILED → 成功返回 Receipt。异常记 WARNING 归为 WITHDRAW_FAILED。
- 补偿由 `UpgradeTransactionService.paid()` 驱动：先扣款，非 SUCCESS 映射；领域变更非 SUCCESS 或抛异常 → `receipt.refund`。
- `Receipt.refund()` 幂等（refunded 标志 + 同一把玩家锁），失败记 SEVERE 审计（player UUID/provider/amount/reason）。
- 软依赖：反射而非编译依赖；`available()` 在任何缺失/未启用/LinkageError/签名不匹配返回 false；`charge` 先查 available，不会出现「不可用却免费成功」。
- PlayerPoints 只能整数（配置层已提前拒绝小数）。
- Vault 经 `ServicesManager.getRegistration(Economy.class)`；非标准/代理实现可能被判不可用。

## 6. 集成与 PAPI

- `ExternalItemAdapter.parseId` 按前缀选择 Provider；每个 Provider 先 `enabledPlugin`，再懒加载并缓存反射方法；异常一律降级 null。消费方 `render/UiItemMaterial`。
- `ExternalTextAdapter.replace` 固定 IA → Oraxen；Oraxen 仅匹配 `<glyph:/>`/`<g:/>`；CraftEngine 字形交给其数据包拦截器。
- PAPI 注册：`KaFurnacePlugin.initializePlaceholderApi()` 先 `isPluginEnabled`，再 `PapiIntegration.register`（失败返回 null）→ 成功返回 `textResolver()`，否则 `withoutPlayerPlaceholders()`。
- 命名 `%kafurnace_<1..10>_<field>%`；field 必须命中白名单，序号 1..10，否则 ``。
- 未购买的有效序号返回稳定空值（数字/时间 0、类型 AIR、状态 IDLE、furnace_type FURNACE、完成时间 `-`、进度条 20 段空条、布尔 false 本地化）。
- 只读：resolver 只调 `FurnaceService::list` 读不可变快照，不推进/不写库。`state`/`state_id` 返回枚举名不本地化。
- 仅两个进度条做 `&` 颜色转换。`persist()=true`。热切换 formatter 不重注册 expansion。
- 不公开 `{furnace_type_name}`、按钮动态 `{percent}`。

## 7. 关键决策、坑、限制与契约

### 关键决策
1. 配置三类更新策略：config.yml 覆盖+备份+选择性回写；upgrades/lang/ui 只补缺失键。
2. upgrades.yml 校验失败拒绝启动（避免免费/歧义购买）。
3. 可选依赖全反射。
4. volatile 不可变快照热重载。
5. 先扣款后落库 + 可审计补偿退款。
6. 权限实时扫描而非缓存。

### 坑
- V2→V3 countdown_format 标量故意丢弃。
- 数值权限「无节点=系统上限」反直觉。
- extractUserValues 跳过配置节但收集叶子，结构变更靠 hasCompatibleType 拒绝。
- UI 安装「预读后写」防半套。
- 用户 UI 的 template-locale 决定合并基线，不是全局 language。
- lang 双语叶子键必须完全一致（ReleaseResourceContractTest）。
- Oraxen 字形依赖其自带 Adventure 内部字段，版本升级易碎。
- 备份文件名带时间戳但无清理。

### 限制
- 无 TODO/FIXME。
- 经济提供者需在目标服验证启用顺序/卸载/Folia 线程；退款再失败只能人工补偿。
- 配置更新不自动修复错误类型/无效材质/错误 Layout/不合理文字；无效 UI 运行时回退内置模板。
- PAPI 读取最近快照，可能落后一个 5 Tick 引擎周期。
- `/kf reload` 不切换数据库连接与数据库类型。
- 无独立 UI/lang/upgrades 自动备份或回滚命令。

### 接口契约
| 提供方 | 消费方 | 契约 |
|---|---|---|
| `MessageService.get/colored` | 全项目 | 缺失键返回 key；`{version}` 自动注入；colored 才转颜色 |
| `UiVariableFormatter.from(messages,config)` | render | 要求 time_format 与 countdown_format 四段非空 |
| `UiVariableFormatter.format` `_raw` 规则 | 菜单/PAPI | 布尔/provider 标量生成 `<key>_raw` |
| `UpgradeConfigService implements FurnaceUpgradeEffects` | FurnaceEngine、render | current() 须 initialize 后调用；倍率只影响新轮次/新燃料 |
| `PaymentService.charge + Receipt.refund + lock` | UpgradeTransactionService.paid | 上层须持 lock 并在非成功/异常时 refund |
| `FurnacePermissionService` | render/navigation | 无节点→系统上限；null subject 放行；管理员绕过 |
| `PapiIntegration.register/textResolver/unregister` | KaFurnacePlugin | null=失败回退；停用须 unregister |
| `ExternalItemAdapter.normalizeId/create` | UiItemMaterial | 非法/缺失返回 null，调用方回退原版 |

### 生命周期顺序
`onLoad`：saveDefaultConfig → messages.initialize → ConfigUpdateService.updateIfNeeded（更新则 reloadConfig+initialize）→ upgradeConfigs.initialize → Libby 下载 JDBC。
`onEnable`：建仓库/引擎 → UpgradeTransactionService(PaymentService) → UiVariableFormatter.from → initializePlaceholderApi → uiConfigs.loadBundle → 控制器/渲染器 → 命令 → 调度。
`onDisable`：取消任务 → unregister PAPI → 关菜单 → pauseAll/close 数据库 → clearRuntimeReferences。

### 测试索引
config：`ConfigUpdateServiceTest`、`UpgradeConfigServiceTest`、`FurnaceUiConfigServiceTest`、`ReleaseResourceContractTest`；i18n：`MessageServiceTest`；permission：`FurnacePermissionServiceTest`；economy：`PaymentServiceTest`；papi：`FurnacePlaceholderResolverTest`；相关：`UpgradeTransactionServiceTest`、`UiVariableFormatterTest`、`FurnaceUiVariablesTest`、`UiTextResolverTest`。
