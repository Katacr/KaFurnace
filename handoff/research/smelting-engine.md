# 调研报告：熔炼领域引擎（furnace / fuel / recipe）

> 范围：`src/main/java/org/katacr/kafurnace/furnace/`、`fuel/`、`recipe/`，共 16 个类。
> 结论：以「绝对毫秒时间 + 单熔炉对象锁 + 不可变快照」为核心的领域层；`FurnaceEngine` 是唯一状态机，`VirtualFurnace` 是可变权威内存对象，`FurnaceData`/`FurnaceSnapshot` 是持久化与对外只读边界。三个包内没有 TODO/FIXME。

## 1. 类职责与关键 public 方法

### furnace 包

| 类 | 职责 | 关键成员（相对路径:行号） |
| --- | --- | --- |
| `FurnaceType` | 三种设备枚举，携带主菜单图标材质 | `FURNACE/BLAST_FURNACE/SMOKER` `furnace/FurnaceType.java:7`；`icon()` `:19` |
| `FurnaceState` | 对外状态枚举 | `IDLE/RUNNING/PAUSED_OFFLINE/BLOCKED_OUTPUT` `furnace/FurnaceState.java:4` |
| `FurnaceItems` | 包内物品工具：空值/复制/签名比较/扣减 | `isEmpty:13`、`copy:18`、`sameSignature:23`、`subtract:31` |
| `FuelSpec` | 单件燃料燃烧毫秒数与返还物 | record；`burnDurationMillis()`、`remainder()` 返回副本 `furnace/FuelSpec.java:17` |
| `FurnaceRecipeSpec` | 稳定配方数据（键/产物/毫秒/单件经验） | record；`result()` 返回副本 `furnace/FurnaceRecipeSpec.java:27` |
| `FurnaceRecipeResolver` | 按设备类型解析配方 | `resolve(FurnaceType, ItemStack)` `furnace/FurnaceRecipeResolver.java:10` |
| `FurnaceFuelRegistry` | 查询物品是否可作燃料 | `resolve(ItemStack)` `furnace/FurnaceFuelRegistry.java:10` |
| `FurnaceUpgradeEffects` | 注入可热重载的燃料时长/熔炼速度倍率 | `NONE:5`；`fuelDurationMultiplier(int):20`、`smeltingSpeedMultiplier(int):23` |
| `FurnaceUpgradeState` | 5 类 1..6 级属性 + 3 类永久能力不可变状态 | `INITIAL_LEVEL=1/MAX_LEVEL=6:14/:15`；`initial():27`、`withLevel():41`、`withUnlock():67`、`level():85`、`unlocked():96` |
| `FurnaceExtraction` | 一次产物取出事务结果 | record `furnace/FurnaceExtraction.java:6`；`item()` `:20` |
| `FurnaceSnapshot` | GUI/外部 API 只读运行快照 | `input():80`、`fuel():87`、`output():92`、`inputs():64`、`fuels():69`、`outputs():74`、`cookRemainingMillis():97`、`burnElapsedMillis():102` |
| `FurnaceData` | 可交给持久化线程的完整数据副本 | `inputs():66`、`fuels():71`、`outputs():76`、`input():82`、`processingResult():100` |
| `VirtualFurnace` | 单座熔炉可变权威内存状态 | `create:76/81`、`restore:95`、`furnaceId:100`、`changeType:131`、`isCompletelyEmpty:139`、`isPausedOffline:150`、`replaceInput:155/160`、`replaceFuel:166/171`、`extractOutput:177/182`、`forfeitDisplayedItem:204`、`snapshot():246`、`data():261`、`restoreData:276` |
| `FurnaceEngine` | 墙上时钟推进燃烧/加工/阻塞/离线暂停的绝对时间状态机 | 构造 `:15/:20`；`advance(VirtualFurnace,long,boolean):36`、`rebaseAsOffline(...):61` |

### fuel / recipe 包

- `VanillaFuelRegistry`：以 `Material.isFuel()` 为全集，叠加显式时长与名称推导；构造 `fuel/VanillaFuelRegistry.java:16`，`resolve(ItemStack):35`。
- `BukkitFurnaceRecipeResolver`：启动时把三种 Bukkit 烹饪配方索引为按 `FurnaceType` 隔离的不可变表；构造 `recipe/BukkitFurnaceRecipeResolver.java:26`，`resolve(FurnaceType,ItemStack):49`，`size():60`/`size(FurnaceType):65`。

## 2. 熔炼核心流程

### 2.1 开始一轮与状态推进（`FurnaceEngine.advanceActive` `furnace/FurnaceEngine.java:80`）

1. 基线校验：`now < lastAdvancedAt` 直接返回，保证时间单调（`:81-84`）。
2. `elapsed = now - lastAdvancedAt`，立即 `lastAdvancedAt = now`（`:86-87`）。
3. 选配方 `resolveInputRecipe`（`:157`）：优先钉住当前轮次；否则按 `slot 0..inputSlotLevel-1` 找第一个可解析槽。设备类型是必需参数。
4. 准备轮次 `prepareVisibleInput`（`:182`）：key/槽位/总时长/产物/经验均未变则提前返回（保进度）；否则写入 `processingResult`、`processingInputSlot`、`recipeKey`，`cookProgressMillis=0`，`cookDurationMillis = scaled(recipe.cookDuration, 1/speed)`（`:196-198`）。
5. 输出空间校验 `canAccept`→`acceptingOutputSlot`（`:296/:301`）：无槽容纳→`BLOCKED_OUTPUT`，本次 elapsed 用于 `burnWithoutCooking`（已点燃燃料照烧），不扣输入（`:102-107`）。
6. 确保有火 `ensureBurning`（`:219`）：`burnRemainingMillis>0` 直接可用；否则按 `slot 0..fuelSlotLevel-1` 找第一种燃料 `consumeFuel`。
7. 同步推进：`step = min(elapsed, burnRemaining, cookRemaining)`，同时 `cookProgress += step`、`burnRemaining -= step`、`elapsed -= step`（`:114-122`）。
8. 完成结算：`cookProgress >= cookDuration` → `settleVisibleInput`（`:248`）。
9. 结算上限：达 `maxSettlementsPerAdvance` 时 `lastAdvancedAt = now - elapsed`，余量留给下次（`:129-131`）。
10. 收尾：再解析下一配方并准备；无有效配方且有结算则 `completedBatchCycle = cycle`（`:135-144`），最后 `calculateState`（`:284`）。

### 2.2 结算与物品守恒（`settleVisibleInput:248`、`addResult:266`）

- 防重复：`settledCycle >= cycle+1` 时只 `resetCook`（`:250-253`）。
- 结算：从 `processingInputSlot` 扣 1 件，`processingResult` 追加到 `acceptingOutputSlot`，经验按 `processingExperiencePerItem * result.getAmount()` 累加，然后 `cycle = settledCycle = targetCycle`，`resetCook`。
- 约定：加工期间原料一直留在可见输入槽，完成时才扣 1 件。
- 取空输入：下一轮解析为空 → `resetInvalidCook` 清进度，同时 `burnWithoutCooking` 继续烧已点燃燃料（`:93-98`）。

### 2.3 绝对毫秒时间

- 唯一时间基线 `VirtualFurnace.lastAdvancedAt`；Tick 只触发 `advance`。
- 离线：`advance` 中 `!ownerOnline && !offlineSmeltingEnabled` 时先 `advanceActive(now)`，再置 `PAUSED_OFFLINE` 并写新基线（`:40-48`）；恢复在线把基线重置为 `now`（`:50-54`），离线时段不补算。
- 载入恢复 `rebaseAsOffline`（`:61`）：已解锁离线熔炼则 `advanceActive` 追赶；未解锁直接置 `PAUSED_OFFLINE` 并丢弃未知停机区间（`:69-75`）。
- 时长缩放 `scaledDuration`（`:320`）：非有限/溢出取 `Long.MAX_VALUE`，否则四舍五入且最小 1ms。

### 2.4 燃料消耗（`consumeFuel:234`）

- 扣 1 件；扣空且 `FuelSpec.remainder` 非空时把返还物放回该槽（`:236-240`）。
- `burnRemainingMillis = currentFuelDurationMillis = scaledDuration(fuelSpec.burnDuration, fuelDurationMultiplier(level))`（`:241-244`）。
- 已点燃燃烧时间与燃料槽解耦：取走槽内剩余燃料不取消当前燃烧。

### 2.5 多槽位

- 逻辑槽固定最多 6：主槽 + additional 各 5（`VirtualFurnace.java:18-25`、`replaceAdditional:410`）。索引 0 是主槽，`1..5` 映射 additional（`inputAt:333`/`setInput:338`），越界抛异常（`requireSlotIndex:439`）。
- 活动数量由升级等级决定，不由列表长度决定（`inputSlotLevel()`/`fuelSlotLevel()`/`outputSlotLevel()`）。
- 输出接受策略 `acceptingOutputSlot`：优先能叠加同类且不超上限的已用槽；否则第一个空槽；再不行 -1 触发阻塞（`:301-317`）。
- 经验按输出槽分开保存：主槽 `outputExperience`，额外槽 `additionalOutputExperiences`；`extractOutput` 按 `extracted/original` 比例发放（`:182-198`）。

### 2.6 配方解析与索引隔离

- `BukkitFurnaceRecipeResolver` 遍历 `Bukkit.recipeIterator()`，按实例类型落 `FurnaceRecipe→FURNACE`、`BlastingRecipe→BLAST_FURNACE`、`SmokingRecipe→SMOKER`（`recipe/BukkitFurnaceRecipeResolver.java:34-40`），`List.copyOf`/`Map.copyOf` 固化。
- `FurnaceRecipeSpec` 用 `recipe.getKey().toString()`、结果副本、`max(1, cookingTime)*50ms`、`getExperience()`（`:70-79`）。
- `resolve` 用 `entries.getOrDefault(type)`，高炉/烟熏不回退普通熔炉配方（`:49-57`）；同输入多配方取迭代顺序第一条。
- `VanillaFuelRegistry` 先显式注册，再遍历 `Material.isFuel()` 用 `putIfAbsent` 兜底，时长按名称规则推导（`fuel/VanillaFuelRegistry.java:16-31`、`:60`）；`LAVA_BUCKET` 返还 `BUCKET`（`:24`）。

## 3. 关键设计决策及原因

1. 不可变快照 + 访问器返回副本（`FurnaceSnapshot`/`FurnaceData` 构造与访问都 clone，additional 固化为不可变 5 位）。原因：Folia 下领域推进/渲染/DB 分属不同线程，共享可变 ItemStack 会导致跨线程串改与复制。
2. 绝对毫秒而非 Tick：卡顿/延迟不改变真实速度；`engine-interval-ticks` 只管检查频率。
3. 单熔炉对象监视器：把「推进→变更→生成 FurnaceData→持久化」绑定为原子事务，保证 revision 与单写队列顺序。
4. 状态机仅 4 态；`RUNNING` 只由「有火」决定，不要求正在加工。
5. 当前轮次钉住（pinned round）：`recipeKey + processingInputSlot + processingResult + cookDurationMillis` 固化，热重载/升级不改写在途轮次。
6. 升级只作用于新点燃燃料/新开始轮次；速度在 `prepareVisibleInput` 用 `1/speed`，效率在 `consumeFuel` 放大时长；倍率来自 `FurnaceUpgradeEffects`（`UpgradeConfigService` 实现，volatile 热重载）。
7. 引擎返回 `boolean changed` 供 service 决定是否保存。
8. 类型切换要求 `isCompletelyEmpty()`；降级若会锁住非空槽则拒绝。

## 4. 踩过的坑 / 边界条件

- 时钟回拨/乱序：`now < lastAdvancedAt` 必须忽略。
- 中途取空原料：清配方进度，但已点燃燃料仍按真实时间燃烧。
- 同类原料只改数量：保留加工进度。
- 换成不同配方原料：从零开始，产物变为新配方产物。
- 加工中原料可见，完成才扣 1 件。
- 燃料槽清空不取消燃烧，已消耗燃料不可返还。
- 输出槽满/不兼容：`BLOCKED_OUTPUT`，不扣输入、不点新燃料；但已点燃燃料继续烧。
- 离线时段完全暂停；载入时未解锁离线熔炼不做未知停机追赶。
- 单次结算上限：余量通过 `lastAdvancedAt = now - elapsed` 顺延，不丢时间。
- 经验按提取比例拆分；`forfeitDisplayedItem` 同步按比例扣输出经验。
- 重复结算防线：`settledCycle >= cycle+1` 只清轮次。
- `forfeitDisplayedItem` 遍历全部 6 个物理槽，是守恒兜底，正常点击不走。
- 返还物时机：`consumeFuel` 仅在燃料堆扣空时才放 `remainder`；可堆叠返还物在未扣空时消耗会丢失（原版仅岩浆桶不可堆叠，当前无影响，扩展自定义燃料需注意）。
- 时长缩放溢出饱和 `Long.MAX_VALUE`、最小 1ms；`maxSettlementsPerAdvance` 必须为正。
- 快照 clamp：`cookProgress/burnProgress` 到 `[0,1]`，elapsed/remaining 到对应 total。
- `FurnaceData` 拒绝负经验、>5 的 additional 列表、非法 `processingInputSlot`；`restoreData` 校验同一 `furnaceId/ownerId/furnaceIndex`。
- `FurnaceItems.subtract` 对非法扣减抛异常（内部不变量守卫）。

## 5. 已知限制

- 三包内无 TODO/FIXME。
- 配方索引只在启用时构建，运行中增删改配方需重启。
- 无自定义配方与完整动态燃料注册；第三方自定义燃料需逐个适配。
- `cook_all_*`、`fuel_sufficient_for_all_input` 及所有 `*_finish_time` 只是展示估算，不能用于扣费/发奖。
- 速度/效率升级不重写在途时长。
- 类型切换要求全空且燃烧归零；已点燃长时燃料无取消/按残值返还。
- 离线追赶无全局总量上限，只有单次 `advance` 的 `maxSettlementsPerAdvance`。

## 6. 对外接口契约

- `FurnaceRecipeResolver.resolve(FurnaceType, ItemStack)`：必须尊重设备类型，返回稳定带 key 的结果。
- `FurnaceFuelRegistry.resolve(ItemStack)`：空/空气/数量≤0 返回 empty。
- `FurnaceUpgradeEffects.fuelDurationMultiplier(int)`/`smeltingSpeedMultiplier(int)`：1 级必须 1.0；调用发生于新点燃燃料/新开始轮次。
- `FurnaceEngine.advance(VirtualFurnace, long, boolean) -> boolean`；`rebaseAsOffline(VirtualFurnace, long) -> boolean`。
- `VirtualFurnace` 构造器私有、字段包私有；外部不得直接 new 或改字段，只用 `snapshot()/data()/restoreData()`。
- 渲染层 `render/FurnaceUiVariables.java:128-131/161-177` 用同一 `scaledDuration` 公式复算展示用燃料时长，改倍率语义需两处同步。
- 扩展升级种类需同步 `FurnaceUpgradeState`、`upgrade/`、持久化列与 UI。

**核心不变量**：时间单调 + 单炉锁 + 快照深拷贝 + 只有活动槽参与加工 + 在途轮次钉住。
