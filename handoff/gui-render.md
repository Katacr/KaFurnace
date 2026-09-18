# 模块交接：GUI 与渲染

> 包：`inventory/`、`render/`（18 类）。详细报告见 `handoff/research/gui-render.md`。

## 现状

`inventory` 负责「取消原版交易 → 用快照重放受控事务 → 每 Tick 对比最后渲染基线做物品守恒」；`render` 负责「把已验证的字符 Layout + 不可变快照解析成显示物品与文本」。两包无 TODO/FIXME。

- 详细熔炉核心：`FurnaceInventoryController`（928 行），按 viewer 维护会话、守恒任务、closingSessions。
- 主菜单/升级菜单：`FurnaceNavigationController`（479 行），共用 `sessions: Map<UUID, InventoryHolder>`。
- 事件桥：`FurnaceListener`，click/drag 优先级 `HIGHEST`、`ignoreCancelled=false`。
- Holder：`MainMenuHolder`、`UpgradeMenuHolder`、`VirtualFurnaceHolder`（含渲染基线与 revision）。
- 工具：`InventoryTransfer`（复刻原版左右键）、`InventoryReconciliation`（守恒）、`UiActionExecutor`（close/command/console）。
- 渲染：`ChestFurnaceRenderer`、`NavigationMenuRenderer`、`FurnaceUiLayout`、`NavigationUiLayout`、`FurnaceUiVariables`、`UiVariableFormatter`、`UiTextResolver`、`UiItemMaterial`、`UiButtonActions`。

## Layout 契约

- 1..6 行、每行恰好 9 字符、空格空槽、非空字符必须有 `button.<char>`。
- 详细熔炉：`i/f/o` 各 1..6，禁 dynamic 与 actions；可见数 = `min(布局数量, 升级等级)`。
- 主菜单：要求 `f` 1..10 + `b`，`f` 必须有 `empty-display`，`f/b` 禁 actions（**不要求 `u`**）。
- 升级菜单：要求 `n/b/s/r`，可选 `i/f/o/e/v/l/a/c` 各 0..1，全部禁 actions。
- 解析失败由 UI 配置服务回退同 `template-locale` 的 JAR 模板。

## 物品守恒

- 基线是**最后实际渲染**的槽副本与 revision，不是最新领域快照。
- 这样引擎已推进但尚未刷新的正常消耗不会被误判为外部插件偷物。
- `compare` 按 `isSimilar` 合并物品组（位置无关），顶部槽间换位不产生补偿。
- 补偿：先尝试从背包/光标收回；失败则 `forfeitDisplayedItem` 从虚拟状态扣除；再渲染 + 更新基线 + 返还多余物品。
- `refresh`/`renderSnapshot` 用 `isOlderThanRendered` 拒绝迟到 revision。

## 文本与物品解析顺序

文本（`UiTextResolver.resolve:63`）：内置 `{}` → 玩家 PAPI `%..%` → 外部字形（IA→Oraxen）→ `&` 颜色。命令动作只解析 `{}`/PAPI，不做颜色/字形转换。

物品（`UiItemMaterial.parse:38`）：`minecraft:` 原版（含 AIR）→ `itemsadder|ia`/`oraxen`/`craftengine|ce` 外部 → 失败抛 IllegalArgumentException。外部物品运行时反射创建，失败返回 null 并每 ID 只告警一次；不参与动态材质覆盖，堆叠上限固定 64。

变量：`true/false/vault/playerpoints` 本地化并生成同名 `_raw`；条件/脚本判断用 `_raw`。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| 取消原版交易，显式重放 | 每次变更都经 FurnaceService 关键保存，防止绕过 |
| 守恒基线 = 最后渲染 | 解决 Folia 全局推进与玩家线程渲染竞态 |
| viewer/owner 分离 | 管理员代开时事务仍以 owner 定位 |
| 渲染只消费不可变快照 | GUI 与领域解耦 |
| Layout 加载期严格校验 + 回退 | 坏配置不崩溃、不半渲染 |
| 输出槽只读 | 从交互层杜绝刷产物 |
| closingSessions | 重载/关服期间点击/拖拽只取消 |
| Folia 停用只丢引用 | 插件已禁用不再调度 |

## 踩过的坑

- 后台快照必须经 `scheduler.runPlayer(viewerId,…)` 在查看者线程渲染；禁止全局任务直接 `setItem`。
- 升级菜单**不随引擎自动刷新**，只在重开时重建。
- 守恒修复后必须 `recordRendered`，否则基线滞后反复补偿。
- `handleClose` 对 closingSessions 命中的关闭不做守恒。
- 主菜单 `f` 左键打开详情前必须 `sessions.remove`。
- 会话识别需兼容包装顶部库存的服务端（`resolveHolder` 回退用登记的库存实例）。
- `DynamicType.COMPLETED`/`VARIABLES` 已解析但渲染未特殊处理。
- 守恒极端失败（无法收回 + forfeit 被 DB 拒绝）只记 `plugin.inventory-conservation-failed`，可能物品损失。

## 待办 / 关注

- [ ] 文档漂移：架构文档称主菜单必须 `f/u/b`，代码只要求 `f/b`。
- [ ] `DynamicType.COMPLETED`/`VARIABLES` 未实现渲染分支（如产品需要）。
- [ ] 升级菜单不自动实时刷新（如产品需要）。
- [ ] 与自定义背包/堆叠/绑定物品/区域限制插件组合需回归验证，存极端物品损失风险。
- [ ] `cook_all_*`、`fuel_sufficient_for_all_input` 仅展示估算。

## 相关测试

`render/ChestFurnaceLayoutTest`（15）、`inventory/InventoryTransferTest`（6）、`render/UiVariableFormatterTest`（6）、`render/UiTextResolverTest`（5）、`inventory/FurnaceInventorySessionTest`（5）、`inventory/InventoryReconciliationTest`（3）、`inventory/FurnaceNavigationControllerTest`（2）、`render/FurnaceUiVariablesTest`（2）、`render/NavigationUiLayoutTest`（2）、`inventory/UiActionExecutorTest`（1）。
