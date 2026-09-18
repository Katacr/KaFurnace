# 模块交接：熔炼领域引擎

> 包：`furnace/`、`fuel/`、`recipe/`（16 类）。详细报告见 `handoff/research/smelting-engine.md`。

## 现状

以**绝对毫秒时间 + 单熔炉对象锁 + 不可变快照**为核心的领域层。三包内无 TODO/FIXME。

- `FurnaceEngine`（`furnace/FurnaceEngine.java`）：唯一状态机，`advance(furnace, now, ownerOnline):36` 返回是否有变更；`rebaseAsOffline(furnace, now):61` 用于载入恢复。
- `VirtualFurnace`：可变权威内存对象，构造器私有、字段包私有；对外只用 `snapshot()/data()/restoreData()`。逻辑槽主槽 + additional 各 5，活动数量由升级等级决定。
- `FurnaceSnapshot` / `FurnaceData`：只读快照 / 持久化副本，ItemStack 访问器返回副本，additional 固化为不可变 5 位。
- `FurnaceState`：`IDLE/RUNNING/PAUSED_OFFLINE/BLOCKED_OUTPUT`（`RUNNING` 只由「有火」决定）。
- `FurnaceUpgradeState`：5 类 1..6 级 + 3 类永久能力，不可变。
- `FurnaceUpgradeEffects`：注入燃料时长/速度倍率；`UpgradeConfigService` 是唯一生产实现（volatile 热重载）。
- `BukkitFurnaceRecipeResolver`：按 `FurnaceType` 隔离三种配方，设备类型是必需参数。
- `VanillaFuelRegistry`：以 `Material.isFuel()` 为全集，叠加显式时长与名称推导。

## 熔炼流程要点

1. 每轮 `now < lastAdvancedAt` 忽略；`elapsed` 计算后立即写新基线。
2. 优先钉住当前轮次；否则按活动槽顺序找第一个可解析槽。
3. 输出无槽容纳 → `BLOCKED_OUTPUT`，已点燃燃料照烧但不扣输入、不点新燃料。
4. `step = min(elapsed, burnRemaining, cookRemaining)` 同步推进。
5. 完成时才从输入槽扣 1 件、追加产物与经验；加工期间原料保持可见。
6. 达 `maxSettlementsPerAdvance` 时余量时间顺延到下次。
7. 离线未解锁时暂停；已解锁按绝对时间追赶；载入未解锁不补算未知停机。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| 绝对毫秒而非 Tick | 卡顿/延迟不改变真实熔炼速度 |
| 单炉对象监视器 | 让推进/变更/持久化原子，保证 revision 顺序 |
| 不可变快照 | Folia 多线程下防止共享可变 ItemStack 串改/复制 |
| 在途轮次钉住 | 热重载/升级不改变已开始轮次 |
| 升级只作用于新轮次/新燃料 | 语义可预期，避免中途改时长 |

## 踩过的坑

- 同级原料只改数量必须保留进度；换配方必须清零。
- 燃料槽清空不取消燃烧；已消耗燃料不可返还。
- `consumeFuel` 仅在燃料堆扣空时才放返还物；可堆叠返还物在未扣空时消耗会丢失（当前仅岩浆桶，无影响，扩展自定义燃料需注意）。
- `forfeitDisplayedItem` 遍历全部 6 个物理槽，是守恒兜底，正常点击不走。
- 快照进度 clamp 到 `[0,1]`；`scaledDuration` 溢出饱和 `Long.MAX_VALUE`、最小 1ms。
- `FurnaceData` 拒绝负经验、>5 additional、非法 `processingInputSlot`。

## 待办 / 关注

- [ ] 运行中由其他插件增删改配方不生效，需重启（`KNOWN_LIMITATIONS.md:45`）。
- [ ] 无自定义配方/完整动态燃料注册，第三方燃料需逐个适配。
- [ ] `cook_all_*`、`fuel_sufficient_for_all_input`、`*_finish_time` 仅为展示估算，禁止用于扣费/发奖。
- [ ] 速度/效率升级不重写在途时长（产品若要求需改引擎与文档）。
- [ ] 渲染层 `render/FurnaceUiVariables.java:128-131/161-177` 复算展示燃料时长，与引擎 `scaledDuration` 同公式，改倍率语义须两处同步。

## 相关测试

`furnace/FurnaceEngineTest`（16）、`fuel/VanillaFuelRegistryTest`（2）。
