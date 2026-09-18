# 模块交接：配置 / 语言 / 权限 / 经济 / 集成 / PAPI

> 包：`config/`、`i18n/`、`permission/`、`economy/`、`integration/`、`papi/`（16 类）。详细报告见 `handoff/research/config-integrations.md`。

## 现状

统一设计哲学：可选依赖反射软桥接、配置更新「只补缺失键不覆盖用户值」、运行期状态用 volatile/不可变快照原子热切换、失败尽量降级。例外：config.yml 升级覆盖+备份+回写；upgrades.yml 校验失败**阻止插件启动**（有意为之）。无 TODO/FIXME。

- `ConfigUpdateService`：config.yml 版本升级（`CURRENT_CONFIG_VERSION=3`），备份 → 覆盖 → 选择性回写 → 失败恢复。
- `UpgradeConfigService`：upgrades.yml（版本 2）严格解析四类价格矩阵，实现 `FurnaceUpgradeEffects` 供引擎读倍率，支持热重载。
- `FurnaceUiConfigService`：三份 `ui/*.yml` 双语模板安装与增量补键（`ui-version`/`template-locale`）。
- `MessageService`：中英语言文件补键、`Map.copyOf` 原子切换、`{version}` 注入。
- `FurnacePermissionService`：四组节点实时读取，无缓存。
- `PaymentService` + `VaultPaymentGateway`/`PlayerPointsPaymentGateway`：扣款与幂等退款。
- `ExternalItemAdapter`/`ExternalTextAdapter`：ItemsAdder/Oraxen/CraftEngine 反射桥。
- `PapiIntegration`/`KaFurnacePlaceholderExpansion`/`FurnacePlaceholderResolver`：只读 PAPI 变量。

## 配置更新策略对比

| 文件 | 策略 | 失败行为 |
| --- | --- | --- |
| `config.yml` | 备份 → JAR 默认覆盖 → 仅回写「新结构仍有且类型兼容」的用户键（当前 `config-version=4`，新增 `cross-server.enabled`） | 恢复备份 |
| `upgrades.yml` | 只补缺失叶子键（独立版本） | 解析失败阻止启动 |
| `lang/*.yml` | 只补缺失叶子键与空节 | 回退 JAR 资源 |
| `ui/*.yml` | 只补缺失值 + 推进 ui-version；用户 `template-locale` 决定合并基线 | 运行时回退 JAR 模板 |

## 权限节点

```text
kafurnace.limit.furnaces.<1-10>               # 默认 false
kafurnace.limit.upgrade.<属性>.<1-6>          # 属性=input_slot/fuel_slot/output_slot/fuel_efficiency/smelting_speed
kafurnace.unlock.<能力>                        # 默认 true
kafurnace.type.<炉型>                          # 默认 true
kafurnace.admin[.furnace.view|modify|open]    # 默认 op
```

**反直觉点**：普通玩家若没有任何数值节点，回退系统上限（10 座 / 6 级），不是 1。要限制必须显式授予节点。权限实时读取，LuckPerms 改动无需重载。

## 经济与 `_raw` 约定

- `charge` 顺序：provider 可用 → 余额足够（等于允许）→ withdraw。失败映射 `PROVIDER_UNAVAILABLE`/`INSUFFICIENT_FUNDS`/`WITHDRAW_FAILED`。
- 收费唯一入口 `UpgradeTransactionService.paid`：先扣款，领域变更失败或抛异常则 `receipt.refund`（幂等，同一把玩家锁）。退款再失败记 SEVERE 审计。
- UI 中布尔/provider 字段自动生成 `<key>_raw`，条件与脚本用 `_raw`；显示用本地化值。
- PAPI：`%kafurnace_<1..10>_<字段>%`，字段白名单约 90 个；未购买有效序号返回稳定空值；只读，不推进不写库；仅两个进度条转颜色。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| 三类配置更新策略分离 | 主配置结构可能大改，语言/UI/upgrades 用户自定义密度高 |
| upgrades.yml 无效即拒绝启动 | 避免免费/歧义购买 |
| 可选依赖全反射 | 软依赖缺失不致类加载失败 |
| volatile 不可变快照 | 运行线程无锁并发读、热重载 |
| 先扣款后落库 + 幂等退款 | 不出现未付款成功 |
| 权限实时扫描 | LuckPerms 改动免重载 |

## 踩过的坑

- V2→V3 `countdown_format` 由标量变节，旧值被有意丢弃，不会覆盖新节。
- UI 安装「预读全部模板到内存再写」，JAR 缺任一模板则不建目录、不半套。
- 用户 UI 的 `template-locale`（不是全局 language）决定合并基线。
- lang 双语叶子键必须完全一致，否则切语言显示键名（`ReleaseResourceContractTest` 校验）。
- Oraxen 字形依赖其自带 Adventure 内部字段，版本升级易碎。
- 备份文件名带时间戳但无清理；只有 config.yml 有备份。
- `ExternalItemAdapter` 上游 API 签名变化会静默判为不可用。

## 待办 / 关注

- [ ] `/kf reload` 不切换数据库连接与数据库类型（config.yml 类型/参数变更须重启）。
- [ ] 无独立 UI/lang/upgrades 自动备份或回滚命令。
- [ ] PAPI 读取最近快照，可能落后一个 5 Tick 引擎周期。
- [ ] 新增语言需同步三处：`KaFurnaceCommand.LOCALES`、`KaFurnacePlugin.setLanguage`、`templates/`。
- [ ] 经济提供者需在目标服验证启用顺序、卸载、Folia 线程。
- [ ] 配置更新不自动修复错误类型/无效材质/错误 Layout/不合理文字。

## 相关测试

`config/ConfigUpdateServiceTest`（5）、`config/UpgradeConfigServiceTest`（4）、`config/FurnaceUiConfigServiceTest`（4）、`config/ReleaseResourceContractTest`（3）、`i18n/MessageServiceTest`（3）、`permission/FurnacePermissionServiceTest`（3）、`economy/PaymentServiceTest`（2）、`papi/FurnacePlaceholderResolverTest`（4）。
