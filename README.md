# KaFurnace

KaFurnace 是一个使用箱子 GUI 的个人虚拟熔炉插件。原料、燃料和产物完全保存在插件的虚拟状态与 SQLite 或 MySQL 数据库中，不绑定世界方块库存。

## 功能概览

- 系统支持每名玩家最多 10 座独立熔炉，并可通过权限为不同玩家组设置实际数量上限；免费初始数量可配置为 `0..10`；
- 支持普通熔炉、高炉和烟熏炉，分别使用 Bukkit `FurnaceRecipe`、`BlastingRecipe` 和 `SmokingRecipe`；
- 主菜单提供熔炉列表和按 `upgrades.yml` 收费的购买、类型切换、等级升级与永久解锁入口；
- Vault 与 PlayerPoints 是软依赖，配置使用的经济提供者不可用时拒绝购买；数据库失败会恢复状态并尝试退款；
- 支持五类 `1..6` 级属性：燃料效率、熔炼速度和三类最多 6 个虚拟槽位；
- 支持每炉独立解锁离线熔炼、在线自动配送和一次性完成通知；
- 箱子 GUI 没有原版配方书入口，避免客户端自动配方搬运绕过虚拟事务；
- 打开中的状态默认每 5 Tick 刷新，但熔炼时间使用绝对毫秒计算，不依赖 Tick 准确性；
- 未解锁离线熔炼时暂停；解锁后按绝对时间在离线期间继续推进；
- 支持 SQLite 与 MySQL，并持久化多槽、升级效果、永久能力、经验和通知批次；
- 可选跨服同步：多个子服共享同一数据库时按玩家登录/退出加载与写回，避免旧内存快照覆盖其他子服；
- 支持 Spigot/Paper 1.16.5 编译基线，并通过专用调度适配器支持 Folia；
- 可选支持 PlaceholderAPI，UI 可使用其他扩展变量，并对外提供各序号熔炉的只读变量；
- 可选支持 ItemsAdder、Oraxen 和 CraftEngine 的 UI 字形与自定义显示物品；
- 不使用 NMS 或 ProtocolLib。

## 命令

| 命令 | 权限 | 用途 |
| --- | --- | --- |
| `/kf` | `kafurnace.use` | 打开个人熔炉列表主菜单 |
| `/kf open <1-10>` | `kafurnace.use` | 按稳定序号快捷打开自己的熔炉 |
| `/kf help` | `kafurnace.use` | 显示按权限过滤的帮助 |
| `/kf lang` | `kafurnace.use` | 查看当前全局消息语言 |
| `/kf lang <zh_CN\|en_US>` | `kafurnace.admin` | 设置消息语言并重载 |
| `/kf reload` | `kafurnace.admin` | 重载主配置、升级配置、语言、三份 UI 和调度周期 |
| `/kf ui <zh_CN\|en_US>` | `kafurnace.admin` | 释放所选语言中缺失的 UI 菜单，不覆盖已有文件 |
| `/kf admin <玩家\|UUID> <1-10> open` | `kafurnace.admin.furnace.open` | 打开并操作指定玩家的现有熔炉 |
| `/kf admin furnace <玩家\|UUID> <1-10> get` | `kafurnace.admin.furnace.view` | 查看升级与解锁状态 |
| `/kf admin furnace <玩家\|UUID> <1-10> <set\|reset> ...` | `kafurnace.admin.furnace.modify` | 强制设置或重置升级状态 |

`/kafurnace` 与 `/kf` 等价。`kafurnace.use` 默认对所有玩家开放，`kafurnace.admin` 默认仅 OP 拥有。管理员代开不会创建目标玩家尚未拥有的熔炉；目标玩家离线时仍遵守该熔炉的离线熔炼设置。

## 玩家权限限制

KaFurnace 可分别限制玩家可拥有的熔炉数量、五项属性的最高等级、三项永久能力能否购买，以及能否切换为普通熔炉、高炉或烟熏炉。默认保持 10 座、最高 6 级且全部能力和炉型可用。主要节点格式为：

```text
kafurnace.limit.furnaces.<1-10>
kafurnace.limit.upgrade.<属性>.<1-6>
kafurnace.unlock.<能力>
kafurnace.type.<炉型>
```

权限在菜单刷新和事务开始时实时读取，并且在任何经济扣款前校验。降低上限不会删除已有熔炉、回退已有等级或撤销永久能力。完整节点、默认值和 LuckPerms 示例见[权限文档](docs/perm/permissions.md)。

## 首次 UI 初始化

插件首次启动释放 `config.yml`、`upgrades.yml` 和双语语言文件，不创建 `plugins/KaFurnace/ui/`。

管理员首次执行 `/kf` 时会看到中文与英文模板按钮。普通玩家在 UI 初始化前只会收到联系管理员的提示。管理员选择模板后，插件一次释放：

```text
plugins/KaFurnace/ui/main.yml
plugins/KaFurnace/ui/furnace.yml
plugins/KaFurnace/ui/upgrade.yml
```

安装过程遵循以下规则：

- 写入前预检三份 JAR 内模板，资源不完整时不留下半套 UI；
- 只复制缺失文件，任何已有文件都不会被覆盖；
- 每份文件使用 `template-locale` 记录其模板语言；
- 模板更新时只补齐该模板语言中的缺失键，保留用户已有布局、文本、材质和额外节点；
- UI 文本直接写在菜单 YAML 中，不引用 `lang` 键；
- 无效用户布局不会被覆盖，运行时记录原因并回退到同语言内置模板。

选择英文模板完成第一次初始化时，全局消息语言也会切换为 `en_US`。以后执行 `/kf lang` 只切换消息语言，不覆盖 UI 文本。

## 主菜单与设备类型

主菜单的 `f` 字符按布局顺序映射玩家的熔炉列表，最多显示 10 座。`initial-furnace-count` 决定玩家首次使用时免费补足的普通熔炉数量，并受玩家数量权限上限约束；设置为 `0` 时第一座也必须通过购买按钮取得。购买按钮按 `upgrades.yml` 中目标序号价格创建下一座普通熔炉，达到上限后拒绝创建。

左键点击主菜单中的熔炉图标会打开详细熔炉，右键会直接打开该炉的完整升级菜单；详细熔炉中的 `L` 熔炉信息按钮也可进入同一升级菜单。设备类型包括：

| 类型 | 配方来源 | 配方速度 |
| --- | --- | --- |
| 普通熔炉 | Bukkit `FurnaceRecipe` | 使用配方自身 `cookingTime` |
| 高炉 | Bukkit `BlastingRecipe` | 使用配方自身 `cookingTime` |
| 烟熏炉 | Bukkit `SmokingRecipe` | 使用配方自身 `cookingTime` |

三种类型的配方索引互相隔离。每次切换按目标类型价格收费；选择当前类型不收费。切换前必须取空全部原料、燃料和产物，并等待当前燃烧时间归零。

升级菜单同时提供 `input_slot`、`fuel_slot`、`output_slot`、`fuel_efficiency`、`smelting_speed` 五类逐级属性，以及 `offline_smelting`、`auto_output_delivery`、`completion_notification` 三类永久能力。速度和效率只作用于之后开始的轮次或之后点燃的燃料。

## 熔炼与物品规则

每次 GUI 事务先把指定熔炉结算到点击发生的绝对时间，再执行物品搬运。

- 熔炼开始与进行期间，原料保留在可见输入槽；
- 一轮完成时才原子扣除 1 件原料并写入产物与经验；
- 中途取空原料会清除当前轮进度；
- 更换为不同配方的原料会从零开始，同类原料只改变数量时保留进度；
- 已点燃的燃料已经消耗，取走燃料槽余量不会取消当前燃烧时间；
- 输出槽满或不兼容时停止产出，不扣除输入；
- 结果槽只能取出，经验按实际提取数量分配；
- 不支持的顶部拖拽、数字键交换、双击收集和丢弃键会被取消；
- 每个详细熔炉视图每 Tick 对比最后渲染基线执行物品守恒检查，补偿其他插件绕过 KaFurnace 事务造成的直接改写，同时不把尚未刷新的正常熔炼消耗返还玩家。

## UI Layout

三份菜单均使用类似 KaLogin 的字符矩阵：`Layout` 包含 1 到 6 行，每行必须恰好 9 个字符。空格表示空槽，其他字符必须存在对应的 `button` 定义。

详细熔炉菜单固定保留：

| 字符 | 用途 | 数量 |
| --- | --- | --- |
| `i` | 原料位置 | `1..6`，活动数量等于原料槽等级 |
| `f` | 燃料位置 | `1..6`，活动数量等于燃料槽等级 |
| `o` | 输出位置 | `1..6`，活动数量等于产物槽等级且只能取出 |

默认中文详细熔炉布局如下：

```yaml
Layout:
  - "##L#S#C##"
  - "#iii#####"
  - "#iii##oo#"
  - "##B##Poo#"
  - "#fff##oo#"
  - "#fff#####"
```

标题、名称与 Lore 支持 `&` 颜色代码、PAPI `%变量%`、ItemsAdder/Oraxen/CraftEngine 字形及内置变量。`display.material` 支持原版材质、`AIR`，以及 `itemsadder:`/`ia:`、`oraxen:`、`craftengine:`/`ce:` 外部物品 ID；cook/burn 按钮还支持按实际列表长度动态切换进度图标。`AIR` 只隐藏显示物，不取消字符对应的功能。`dynamic: variables` 可用于需要周期刷新的自定义信息按钮；非动态、非保留按钮还可通过 `actions.left-click/right-click` 执行 `close`、玩家命令或控制台命令。完整格式和 CraftEngine 容器拦截要求见[界面自定义文档](docs/features/ui.md)。

### 常用变量

| 分组 | 变量 |
| --- | --- |
| 熔炉标识 | `{furnace_index}`、`{furnace_type}`、`{furnace_type_name}` |
| 状态与统计 | `{state}`、`{state_id}`、`{completed}` |
| 物品槽 | `{input_type}`、`{input_amount}`、`{fuel_type}`、`{fuel_amount}`、`{output_type}`、`{output_amount}` |
| 熔炼比例与进度条 | `{cook_progress}`、`{cook_percent}`、`{cook_progress_bar}` |
| 熔炼时间 | `{cook_elapsed_ms}`、`{cook_elapsed_seconds}`、`{cook_total_ms}`、`{cook_total_seconds}`、`{cook_remaining_ms}`、`{cook_remaining_seconds}` |
| 可读熔炼时间 | `{cook_elapsed_time}`、`{cook_total_time}`、`{cook_remaining_time}`、`{cook_all_remaining_time}` |
| 熔炼时间别名 | `{cook_progress_seconds}`、`{smelt_progress_seconds}`、`{smelt_total_seconds}`、`{smelt_remaining_seconds}` |
| 燃料比例与进度条 | `{burn_progress}`、`{burn_remaining_percent}`、`{burn_percent}`、`{burn_progress_bar}` |
| 燃料时间 | `{burn_elapsed_ms}`、`{burn_elapsed_seconds}`、`{burn_total_ms}`、`{burn_total_seconds}`、`{burn_remaining_ms}`、`{burn_remaining_seconds}` |
| 可读燃料时间 | `{burn_elapsed_time}`、`{burn_total_time}`、`{burn_remaining_time}`、`{fuel_all_remaining_time}` |
| 燃料时间别名 | `{burn_progress_seconds}`、`{fuel_elapsed_seconds}`、`{fuel_time_seconds}`、`{fuel_total_seconds}`、`{fuel_remaining_seconds}` |
| 全部燃料估算 | `{fuel_all_remaining_ms}`、`{fuel_all_remaining_seconds}`、`{fuel_sufficient_for_all_input}` |
| 全部原料估算 | `{cook_all_total_ms}`、`{cook_all_total_seconds}`、`{cook_all_remaining_ms}`、`{cook_all_remaining_seconds}`、`{estimated_all_seconds}`、`{estimated_remaining_seconds}`、`{cook_all_finish_epoch_ms}`、`{cook_all_finish_time}` |
| 动态上下文 | `{percent}`，在熔炼与燃料按钮中分别表示对应百分比 |
| 升级状态 | `{fuel_efficiency_level}`、`{smelting_speed_level}`、`{input_slot_level}`、`{fuel_slot_level}`、`{output_slot_level}`、`{offline_smelting_enabled}`、`{auto_output_delivery_enabled}`、`{completion_notification_enabled}` |
| 权限状态 | `{furnace_purchase_allowed}`、`{<属性>_permission_max_level}`、`{<属性>_allowed}`、`{<能力>_allowed}`、`{type_<炉型>_allowed}` |

`{cook_progress_bar}` 与 `{burn_progress_bar}` 都由固定 20 个 `|` 构成并自带颜色。熔炼条随完成比例增加，燃料条按当前燃料剩余比例减少。所有 `remaining_seconds` 及其剩余时间别名都向上取整为整数秒，避免倒计时未完成时提前显示 `0`。

全部燃料时间等于当前已点燃燃料的剩余时间，加上燃料槽内每件未点燃燃料的实际可燃烧时间。`{fuel_sufficient_for_all_input}` 只在存在可估算的有效原料且上述燃料时间足以覆盖全部原料剩余熔炼时间时返回本地化的“是”，其他情况返回“否”。布尔值和 `vault`/`playerpoints` 提供者名称均按语言文件显示；条件和脚本应读取自动生成的 `_raw` 变量。

`time_format` 控制理论完成时刻；`countdown_format.day/hour/minute/second` 分别设置天、时、分、秒的字面量单位文本，整数由插件自动添加且不补前导零。全部 `*_time` 只拼接非零区间，零时长使用秒单位显示。原有 `*_ms` 与 `*_seconds` 保持纯数字。全部完成时间假设当前配方不变、燃料持续充足且输出不阻塞，只用于展示，不参与业务结算。

### PlaceholderAPI

安装 PlaceholderAPI 后，三份 UI 的标题、按钮名称和 Lore 都可使用任意 `%变量%`，KaFurnace 也会公开 `%kafurnace_<1..10>_<字段>%` 只读变量。完整变量表、返回规则和使用示例见独立的[中文 PlaceholderAPI 文档](docs/PlaceholderAPI.md)或 [English PlaceholderAPI documentation](docs-en/PlaceholderAPI.md)。

## 配置与数据更新

运行文件：

```text
plugins/KaFurnace/config.yml
plugins/KaFurnace/upgrades.yml
plugins/KaFurnace/lang/zh_CN.yml
plugins/KaFurnace/lang/en_US.yml
plugins/KaFurnace/ui/*.yml
plugins/KaFurnace/furnaces.db  # SQLite 模式
libraries/                     # 所选 JDBC 驱动
```

- `config-version` 由插件维护；配置结构更新时先创建带结构版本和时间戳的备份，再写入新的默认配置，并只恢复名称和节点类型都兼容的用户键；
- `upgrades.yml` 使用独立配置版本，更新时只补齐缺失叶子键；重载时先完整校验价格、提供者和效果倍率再应用；
- 中英文语言文件每次加载都会补齐缺失叶子键和配置节，不覆盖已有翻译；
- `time_format` 和 `countdown_format` 控制 UI/PAPI 时间文本，修改后通过 `/kf reload` 生效；
- UI 使用独立的 `ui-version` 和 `template-locale` 管理增量补键，不进入 `config.yml`；
- `database.type` 支持 `sqlite` 和 `mysql`，数据库类型与连接参数变更后必须完整重启；
- SQLite 使用 `journal_mode=WAL` 与 `synchronous=FULL`，在主机断电时尽量保证已确认数据落盘，代价是写入变慢；高延迟环境建议使用 MySQL；
- `cross-server.enabled` 默认 `false`；多个子服共享同一数据库时开启，修改后必须完整重启；
- 切换数据库不会自动搬迁数据；变更前应取空虚拟物品、停止服务器并备份原数据库。

## 跨服部署（可选）

当多个子服通过代理组成群组并共享同一数据库时，将各服的 `cross-server.enabled` 设为 `true`（需重启）。启用后：

- 插件启动不再加载全部玩家，玩家登录/转入时按 `owner_id` 从数据库加载其全部熔炉；
- 玩家退出/转出时在异步线程写回并释放内存，不阻塞服务器主线程；转服由同一数据库完成数据交接；
- 后台推进与检查点只处理本服当前持有的玩家，管理员查看/代管离线玩家时按需加载；
- 关闭熔炉界面、玩家退出会及时提交该玩家快照，插件卸载/关服仍阻塞写回；
- 玩家同一时刻只会处于一个子服，因此按玩家生命周期交接即可，无需分布式锁。

未开启时保持单服行为：启动加载全部、退出仅暂停。

写入时机与可靠性说明：

- 放入/取出/购买/升级等物品所有权事务始终阻塞确认，保证不刷物品、不丢物品；
- 同一玩家多座熔炉的退出写回合并为单个数据库事务；
- 单服模式的关闭界面/退出为异步提交，插件卸载/关服时才阻塞等待，正常运行不阻塞主线程。

玩家放入、取出、购买、切换类型、升级、解锁、自动配送、通知认领和守恒扣除属于关键事务：插件会等待 SQLite/MySQL 确认，失败时恢复操作前状态。收费操作在提交失败后尝试原路退款，退款也失败时写入 `SEVERE` 审计日志。普通后台快照按熔炉 ID 合并，`database.write_queue_capacity` 限制等待中的关键写任务数量；迟到的旧 revision 不会覆盖已经确认的新 revision。

## Folia 调度模型

插件在 Folia 上通过官方 API 工作：

- 绝对时间引擎和检查点使用 `GlobalRegionScheduler`；
- 每名玩家的菜单刷新、库存守恒和关闭操作使用该玩家的 `EntityScheduler`；
- 详细视图保存最后渲染的槽位和 revision，守恒检查不会把全局引擎已推进但尚未刷新到 GUI 的差额视为玩家物品；
- 在线状态使用线程安全 UUID 集合，不在全局任务中直接遍历或修改玩家库存；
- 同一座虚拟熔炉的推进、物品变更和持久化快照提交在对象监视器内形成原子事务；
- Spigot/Paper 使用同一调度门面回退到 Bukkit 主线程调度器。

Folia 专用类只在检测到 `RegionizedServer` 后加载，因此 Spigot 1.16.5 不会解析 Folia API。`plugin.yml` 已声明 `folia-supported: true`。

## 依赖与构建

运行时通过已重定位的 Libby 按配置下载 SQLite JDBC `3.42.0.0` 或 MySQL Connector/J `8.4.0`，校验固定 SHA-256 后复用服务端根目录的 `libraries`。首次启动需要 Maven Central 或阿里云 Maven 镜像可用。PlaceholderAPI、Vault、PlayerPoints、ItemsAdder、Oraxen 与 CraftEngine 都是可选运行时插件；使用相应价格提供者时 Vault 还需要 Economy 实现。第三方组件与许可证见 [THIRD_PARTY_NOTICES.md](md/THIRD_PARTY_NOTICES.md)。

插件使用 Java 16 字节码（major version 60）。Gradle 8.14.3 自身需要 JDK 17 或更高版本启动，但编译固定使用 `--release 16`：

```bash
cd /home/plugins/KaFurnace
bash ./gradlew clean test shadowJar
```

产物：

```text
build/libs/KaFurnace-*.jar
```

Folia 服务端本身的 Java 版本要求由对应 Folia 版本决定；插件使用 Java 16 字节码不代表现代 Folia 可以使用 Java 16 启动。

已知限制、运维风险和验收建议见 [KNOWN_LIMITATIONS.md](md/KNOWN_LIMITATIONS.md)。

面向服务器管理员的完整文档见[中文文档](docs/README.md)和[English documentation](docs-en/README.md)。对外发布介绍可直接使用[中文介绍帖](RELEASE_POST_zh_CN.md)或[英文介绍帖](RELEASE_POST_en_US.md)。
