# 调研报告：GUI 与渲染（inventory / render）

> 范围：`src/main/java/org/katacr/kafurnace/inventory/` 与 `render/` 全部 18 个类。
> 一句话总结：`inventory` 负责「取消原版交易 → 用快照重放受控事务 → 每 Tick 对比最后渲染基线做物品守恒」；`render` 负责「把已验证的字符 Layout + 不可变快照解析成显示物品与文本」。核心不变量：渲染只读快照、领域写入只经 `FurnaceService`、GUI 基线只由实际渲染更新、所有玩家库存操作跑在玩家实体线程。

## 1. 类职责与关键方法

### inventory 包

**`FurnaceInventoryController`（928 行，详细熔炉核心）**
- `sessions`、`guardTasks`、`closingSessions`、`persistenceWarnings`：`:47-50`。
- `setUpgradeOpener(BiConsumer)` `:79`（由 `KaFurnacePlugin:158` 注入 `navigation::openUpgrade`）。
- `open(player)` / `open(player,furnaceId)` / `open(viewer,ownerId,furnaceId)` `:84/:91/:96`；私有 `open(player,snapshot)` 建库存、initialize+render、记录基线、`startGuard` `:104-122`。
- `reloadRenderer` `:125-131`；`handleClick :134`；`handleDrag :217-244`；`handleClose :247-255`。
- `refresh(snapshot) :258-271`；`renderSnapshot :274-290`；`processOnlineAbilities :293-309`；`deliverAutoOutput :312-343`。
- `closeAll :346-360`；`discardAllForDisable :363-371`。
- 守恒：`startGuard :374`、`guardOpenView :386`、`reconcileTop :674`、`removeFromPlayer :723`、`returnToPlayer :757`。
- 事务：`interactStorageSlot :423`、`shiftFromPlayer :465`、`shiftFromVirtual :515`、`takeOutputToCursor :573`、`takeOutputToInventory :615`、`grantExperience :643`、`capacity :655`。
- 槽位映射：`storageSlot :788`、`acceptingStorageIndex :805`、`storageItems :821/:830`、`visibleInputs/Fuels/Outputs :855/:860/:865`。
- 会话识别：`resolveHolder :875`、`isCurrentView :892`、`sameInventory :904`。

**`FurnaceListener`（78 行）**：`onInventoryClick` 优先级 `HIGHEST`、`ignoreCancelled=false`，先导航后详情 `:37-42`；`onInventoryDrag :45-50`；`onInventoryClose :53-59`；`onPlayerQuit :62-68`；`onPlayerJoin :71-77`。事件策略被测试固定，属契约。

**`FurnaceNavigationController`（479 行，主菜单/升级菜单）**
- `sessions`/`closingSessions` `:40-41`；`renderer`/`initialFurnaceCount` 为 volatile `:42-43`。
- `openMain :106`、`openOwnedFurnace :128`、`updateInitialFurnaceCount :138`、`ensureInitialFurnaces :146`、`openFurnace :152`、`openUpgrade :167`。
- `handleClick :187`、`handleDrag :215`、`handleClose :227`、`refresh :239`、`reloadRenderer :251`、`closeAll :257`、`discardAllForDisable :280`。
- `handleMainClick :293`、`handleUpgradeClick :344`、`sendTransactionResult :423`、`renderMain :442`、`resolve :458`、`ownedBy :468`；`DirectOpenResult{SUCCESS,NOT_FOUND,PERSISTENCE_FAILED} :474-478`。

**Holder**：`MainMenuHolder`（`ownerId:11`、`furnaceIdsBySlot:12`、`mapFurnaces:34`、`furnaceAt:40`，重复 attach 抛异常）；`UpgradeMenuHolder`（`ownerId:9`、`furnaceId:10`）；`VirtualFurnaceHolder`（`viewerId/ownerId/furnaceId:11-13`、基线 `renderedStorage:15`、`renderedRevision:16`、`recordRendered:64`、`renderedStorage()` 深拷贝 `:79`、`isOlderThanRendered:91`）。

**工具**：`InventoryTransfer.interact(slot,cursor,rightClick,accepted):13`（复刻原版左右键）；`InventoryReconciliation.compare(expected,actual):17`；`UiActionExecutor.execute(player,actions):20`（`close`/`command:`/`console:`）。

### render 包

**`ChestFurnaceRenderer`（289 行）**：构造器多级注入 `:29-78`；`inventorySize:81`、`title:91`、`inputSlot/fuelSlot/outputSlot:96/101/106`、`inputSlots/fuelSlots/outputSlots:111/116/121`；`isLevelSlot:126`；`actions:136`；`initialize:154`；`render:170`（先 renderStorage 三类槽，再刷新 dynamic 按钮）；`variables:235`；`item:250`。

**`NavigationMenuRenderer`（438 行）**：`mainSize/mainTitle/furnaceSlots/isPurchaseSlot:125-147`；`renderMain:155`、`upgradeSize/upgradeTitle/renderUpgrade:195/205/215`；`upgradeTypeAt:226`、`isReturnSlot:240`、`furnaceUpgradeAt:380`、`furnaceUnlockAt:390`；`countVariables:274`、`furnaceVariables:302`、`putUpgradeVariables:326`、`putPrice:363`；`mainActions:245`、`upgradeActions:260`、`resolveActions:291`。

**Layout**：`FurnaceUiLayout`（328 行）常量 `INPUT_KEY/FUEL_KEY/OUTPUT_KEY/MAX_RESERVED_SLOTS=6:17-20`；`from:44`、`validateReservedKey:168`、`readStateMaterials:178`、`readStyle:191`、`readDisplayMaterials:210`、`isStorageKey:163`、`DynamicType:262`、`ButtonDefinition:282`、`materialAtProgress:320`。`NavigationUiLayout`（235 行）：`main:35`、`upgrade:49`、`parse:70`、`actionsAt:154`、`rejectActions:164`。

**解析/格式化**：`FurnaceUiVariables`（250 行）`from:33/38/48`、`putItems:149`、`storedFuelDuration:161`、`putDuration:195`、`remainingSeconds:214`（向上取整）、`progressBar:226`。`UiVariableFormatter`（273 行）`from:46`、`format:83`、`formatScalar:122`、`formatCountdown:147`、`CountdownUnits:207`。`UiTextResolver`（71 行）`resolve:63`。`UiItemMaterial`（108 行）`parse:38`、`create:86`、`acceptsMaterialOverride:81`、`maxStackSize:74`（外部固定 64）。`UiButtonActions`（90 行）`read:22`、`forClick:43`、`validateAction:74`。

## 2. 三类 GUI

### 会话模型

| GUI | Holder | 会话表 | 关键点 |
|---|---|---|---|
| 主菜单 | `MainMenuHolder{ownerId, slot→furnaceId}` | `navigation.sessions` | 每次 renderMain 用 mapFurnaces 重置映射 |
| 升级菜单 | `UpgradeMenuHolder{ownerId, furnaceId}` | 同一张 sessions | 目标炉固定；背景引擎不自动刷新升级菜单 |
| 详细熔炉 | `VirtualFurnaceHolder{...基线...}` | `inventories.sessions`（按 viewer） | 每 Tick runPlayerTimer 守恒；后台刷新走 runPlayer |

主菜单/升级菜单共用 `sessions: Map<UUID, InventoryHolder>`；`resolve():458` 先认 `inventory.getHolder()`，失败退回会话实例（兼容包装顶部库存的服务端）。

### 字符 Layout 规则

- 通用：1..6 行、每行恰好 9 字符、空格空槽、非空字符必须有 `button.<char>`。
- 详细熔炉：`i/f/o` 各 1..6 个，按行列左→右、上→下映射；可见数 = `min(布局数量, 升级等级)`。`i/f/o` 禁 dynamic 与 actions。`DynamicType{NONE,LEVEL,STATE,COMPLETED,COOK,BURN,VARIABLES}:262`。
- 主菜单：要求 `f` 1..10 + `b`，`f` 必须有 `empty-display`，`f`/`b` 禁 actions。**代码不要求 `u`**（架构文档 §6 提到 f/u/b 是文档漂移）。
- 升级菜单：要求 `n/b/s/r`，可选 `i/f/o/e/v/l/a/c` 各 0..1，全部禁 actions。
- 材质阶段校验 amount ≥1 且 ≤ 堆叠上限；`AIR` 合法但渲染为空槽，功能仍有效；外部物品加载期只做格式规范化。
- 解析失败 `IllegalArgumentException` 由 UI 配置服务接住并回退同 template-locale 的 JAR 模板。

### 点击/拖拽拦截（FurnaceListener → 控制器）

**导航菜单**：点击先 `resolve` 命中即 cancel；closingSessions 内吞掉；越界/非左右键吞；再按 holder 分发。
- 主菜单 `handleMainClick`：`b` 仅左键购买；`f` 左键先 `sessions.remove` 再 `furnaceInventories.open`（顺序重要），右键 `openUpgrade`。
- 升级菜单 `handleUpgradeClick`：`r` 仅左键返回；右键把 type/upgrade/unlock 全置 null 只执行普通动作；命中走 `UpgradeTransactionService`。
- 拖拽整体 cancel。

**详细熔炉**：点击顺序 `resolveHolder` → closingSessions → viewer 校验 → `reconcileTop`（修复则取消结束）→ `rawSlot<0` → 底部槽（Shift 走 `shiftFromPlayer`，普通左右键放行）→ 顶部槽一律 cancel（Shift 走 `shiftFromVirtual`）→ `L` 等级槽且 owner==player 打开升级菜单 → 普通 actions → 存储槽分类（OUTPUT 只取，INPUT/FUEL 交互）。拖拽触及顶部槽取消。

### 管理员代开 viewer/owner 分离

- 入口 `/kf admin furnace <玩家|UUID> <n> open`。`openFurnace(viewer, ownerId, index)` 用 `snapshotByIndex` 定位权威炉，再 `open(viewer, ownerId, furnaceId)`。
- 所有物品事务传 `holder.ownerId()`，不传 viewer。授权只允许登记的 viewerId 操作。
- 代开时 viewer≠owner，详情页 `L` 不为管理员打开升级菜单。

## 3. 物品守恒 InventoryReconciliation

- 对比对象是「最后实际渲染基线」，不是最新领域快照。`renderedStorage/renderedRevision` 只在真正写入玩家视图后更新。
- `reconcileTop:674` 取 `holder.renderedStorage()` 为 expected；actual 只读「当前布局可见且已解锁」的槽，顺序 input→fuel→output。
- 这保证：引擎全局推进但尚未刷新的消耗不会被误判为外部插件偷物。
- 对比算法按 `isSimilar` 合并物品组（位置无关），同一物品在顶部槽间换位不产生补偿。
- 补偿流程：`removeFromPlayer` 收回被搬走副本；对 unresolved 调 `forfeitDisplayedItem` 从虚拟状态扣除；不足则记 `plugin.inventory-conservation-failed` 严重日志；重新渲染 + recordRendered，再 `returnToPlayer`，最后 `updateInventory`。返回 true 表示已修复，调用方取消当前事件。
- 防误扣：`refresh`/`renderSnapshot` 用 `isOlderThanRendered` 拒绝迟到 revision。

## 4. 渲染管线

### 文本解析顺序（UiTextResolver.resolve:63-70）
1. 内置 `{key}` 逐条 replace；
2. 玩家 PAPI `%..%`（仅 player!=null 且 playerPlaceholders!=null）；
3. 外部字形（ExternalTextAdapter：先 IA 后 Oraxen；CraftEngine 字形不在此处理）；
4. `ChatColor.translateAlternateColorCodes('&', …)`。
命令动作走 `resolvePlaceholders`（跳过第 3、4 步），保留原始 `&`/`<glyph>`。无 PAPI 时第三方 `%变量%` 原样保留。

### 内置变量
- `FurnaceUiVariables.from:48-146` 产出原始字符串：等级/状态/物品类型数量/进度与时间/全部完成估算/燃料充足性。`burn_progress = percent(1-burnProgress)`，`burn_remaining_percent = percent(burnProgress)`；`cook_percent` 与 `cook_progress` 同义；progressBar 固定 20 段。
- `UiVariableFormatter.format:83-119`：`true/false/vault/playerpoints` 本地化并生成同名 `_raw`；`_ms` → `_time`（剩余类向上取整）；生成 `cook_all_finish_time`；复制 `smelt_*`/`fuel_*`/`estimated_*` 别名；`CountdownUnits` 只拼非零区间，全零输出 `0<second>`。

### 显示物品来源（UiItemMaterial.parse:38-56）
1. 去 `minecraft:` 前缀，`Material.matchMaterial` 命中即原版（含 AIR）；
2. 否则 `ExternalItemAdapter.normalizeId`，按 `itemsadder|ia`、`oraxen`、`craftengine|ce` 规范化；
3. 都失败 → 加载期 IllegalArgumentException（回退模板）。
运行时 `create`：AIR→null；外部物品反射调用各 API；插件未启用/ID 不存在 → null，每 ID 只告警一次。外部物品不参与动态材质覆盖。

### 两类渲染器差异
- `ChestFurnaceRenderer.render`：存储槽按「解锁即真实物品 / 超出显示锁定样式」；动态按钮 STATE 用 stateMaterial、LEVEL 用 type().icon()、COOK/BURN 用进度选材质列表项。
- `NavigationMenuRenderer`：`f` 已拥有槽用 `type().icon()` 覆盖，空位用 emptyStyle；升级菜单写价格/权限变量。

### 动作执行
- 加载期 `UiButtonActions.validateAction` 只接受 `close`、`command:`、`console:`。
- 运行时 `UiActionExecutor.execute` 按序执行；`console:` 在 Folia 走 `scheduler.runGlobal`；`command:` 由玩家执行并去掉可选前导 `/`。

## 5. 关键设计决策

1. 取消原版库存交易，显式重放（`InventoryTransfer`），让每次变更都经 `FurnaceService` 关键保存。
2. 守恒基线 = 最后渲染，而非最新快照，解决 Folia 全局推进与玩家线程渲染竞态。
3. viewer/owner 分离。
4. 渲染仅消费不可变 `FurnaceSnapshot`。
5. Layout 加载期严格校验 + 失败回退 JAR 模板。
6. 动态按钮与自定义动作互斥、保留字符禁动作。
7. 动作文本只解析内置变量/PAPI，不做颜色/字形转换。
8. `_raw` 配对变量供脚本判断。
9. `closingSessions`：重载/关服先标记再关闭，期间点击/拖拽只取消。
10. 输出槽只读。
11. Folia 停用只丢引用（`discardAllForDisable`）。

## 6. 踩过的坑

- 后台推进快照必须经 `scheduler.runPlayer(viewerId,…)` 在查看者实体线程渲染；禁止从全局任务直接 `Inventory#setItem`。
- 主菜单 refresh 走 navigation，但升级菜单不随引擎自动刷新，只在重开时重建。
- `isOlderThanRendered` 在 refresh 与 renderSnapshot 双重过滤；守恒修复后必须 recordRendered。
- `reloadRenderer` 先 `closeAll`；`closeAll` 标记 closingSessions、取消任务、玩家线程 closeInventory 后 cleanup。
- `handleClose` 对 closingSessions 命中的关闭不做守恒。
- 输出只能取；拖拽、数字键交换、双击收集、丢弃被取消；`FurnaceListener` 用 `ignoreCancelled=false`。
- 会话识别兼容：部分服务端包装顶部库存导致 getHolder 丢失，`resolveHolder` 用打开时登记的库存实例回退。
- `COOK`/`BURN` 列表按实际长度等分，burn 用剩余比例选图标；仅 cook/burn 允许列表。
- `STATE` 仅覆盖可覆盖的原版材质，显式 AIR/外部物品不被覆盖。
- `DynamicType.COMPLETED`/`VARIABLES` 已解析但渲染器未做特殊处理（等同基础替换）。
- 守恒极端失败：无法收回且 forfeit 被 DB 拒绝，只记 `plugin.inventory-conservation-failed`，可能物品损失。
- 守恒只覆盖可见且已解锁槽，锁定占位不在范围。
- 主菜单 `f` 左键打开详情前必须 `sessions.remove`，否则会话并存。
- `UiItemMaterial` 外部堆叠上限固定 64，超上限 amount 被截断。

## 7. 已知限制

- 两包内无 TODO/FIXME。
- 文档漂移：架构文档称主菜单必须 f/u/b，代码只要求 f/b，`u` 无点击处理且模板不含。
- `DynamicType.COMPLETED`/`VARIABLES` 定义了但渲染未特殊处理。
- GUI 只实现普通左右键与 Shift；拖拽、数字键、双击、丢弃、配方书、漏斗、真实方块库存、死亡掉落均不支持。
- 守恒/自动配送与自定义背包/堆叠/绑定物品/区域限制插件组合时有极端物品损失风险。
- `cook_all_*`、`fuel_sufficient_for_all_input` 仅为展示估算。
- 速度/效率只影响之后开始/点燃，不重写在途时长。
- 类型切换要求全空且燃料耗尽，无取消长时燃料/按残值返还。
- Folia 停用只清理会话引用，不做在线关闭。

## 8. 接口契约

- `FurnaceInventoryController`：`open` 三种、`setUpgradeOpener`、`reloadRenderer`、`refresh`、`processOnlineAbilities`、`closeAll`/`discardAllForDisable`。所有库存操作须在玩家线程触发。
- `FurnaceNavigationController`：`openMain`、`openOwnedFurnace`、`openFurnace`、`openUpgrade`、`updateInitialFurnaceCount`、`reloadRenderer`、`refresh`、`closeAll`/`discardAllForDisable`，返回 `DirectOpenResult`。
- 渲染器只接受 `FurnaceSnapshot`，不修改领域。
- `FurnaceUiLayout.from` / `NavigationUiLayout.main|upgrade`：加载期抛 IllegalArgumentException（带完整键路径），由 UI 配置服务回退模板。
- 依赖 `FurnaceService` 的 `settle/snapshot/list/ensureInitialFurnaces/replaceInput/replaceFuel/extractOutput/forfeitDisplayedItem/claimCompletionNotification/purchase/changeType`；依赖 `FurnaceRecipeResolver`/`FurnaceFuelRegistry`/`FurnaceUpgradeEffects`/`UpgradeTransactionService`/`FurnacePermissionService`/`UpgradeConfigService.current()`/`KaFurnaceScheduler`/`MessageService`/`ExternalItemAdapter`/`ExternalTextAdapter`。
- 装配：`KaFurnacePlugin:158` 注入升级入口；`:250-258` 热重载重建渲染器；`:279-289` 引擎周期刷新；`:424-440` 停用分平台关闭。
