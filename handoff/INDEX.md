# KaFurnace 交接文档索引

> 项目：`/home/Plugins/KaFurnace`（个人虚拟熔炉插件，v1.0.1）
> 本索引最后更新：2026-09-19
>
> 最近变更：`1.0.2` 新增可选跨服同步(`cross-server.enabled`)、生命周期及时写回、批量事务、SQLite `synchronous=FULL`。详见 `storage-transactions.md`、`command-platform.md`、`changeLog/CHANGELOG_v1.0.2.md`。

## 使用说明

- 新会话开始工作前，先读本索引，再按任务进入对应模块交接文件。
- 模块交接文件记录「模块现状、关键决策及原因、踩过的坑、当前待办」。
- `research/` 存放本次代码级调研的原始详细报告（含大量文件行号引用），模块文件是其精炼版。
- 权威限制清单以 `md/KNOWN_LIMITATIONS.md` 为准；用户文档以 `README.md`、`docs/`、`docs-en/` 为准。

## 交接文件

| 主题 | 所属模块 | 最后更新 | 说明 |
| --- | --- | --- | --- |
| [architecture.md](architecture.md) | 全局 | 2026-09-19 | 项目定位、技术栈、包结构、启动/关闭、关键不变量、文档地图、待办 |
| [smelting-engine.md](smelting-engine.md) | `furnace`/`fuel`/`recipe` | 2026-09-19 | 绝对时间状态机、多槽位、配方燃料、升级效果、边界条件 |
| [storage-transactions.md](storage-transactions.md) | `storage`/`service`/`upgrade` | 2026-09-19 | 单写队列、revision、关键事务阻塞与回滚、经济补偿、表结构 |
| [gui-render.md](gui-render.md) | `inventory`/`render` | 2026-09-19 | 三类 GUI、Layout 契约、物品守恒、文本/物品解析、渲染器 |
| [config-integrations.md](config-integrations.md) | `config`/`i18n`/`permission`/`economy`/`integration`/`papi` | 2026-09-19 | 配置更新策略、语言补键、权限节点、扣款退款、可选插件软桥 |
| [command-platform.md](command-platform.md) | `command`/`platform`/入口/构建/测试 | 2026-09-19 | `/kf` 命令、Folia 调度隔离、生命周期、构建资源、测试索引 |
| [known-issues.md](known-issues.md) | 全局 | 2026-09-19 | 仓库状态、文档漂移、功能/运维限制、修改同步清单 |

## 调研报告（原始）

| 主题 | 覆盖范围 | 最后更新 |
| --- | --- | --- |
| [research/smelting-engine.md](research/smelting-engine.md) | `furnace/`、`fuel/`、`recipe/` | 2026-09-19 |
| [research/storage-service-upgrade.md](research/storage-service-upgrade.md) | `storage/`、`service/`、`upgrade/` | 2026-09-19 |
| [research/gui-render.md](research/gui-render.md) | `inventory/`、`render/` | 2026-09-19 |
| [research/config-integrations.md](research/config-integrations.md) | `config/`、`i18n/`、`permission/`、`economy/`、`integration/`、`papi/` | 2026-09-19 |
| [research/command-platform-build.md](research/command-platform-build.md) | `command/`、`platform/`、`src/folia/`、入口、构建、测试 | 2026-09-19 |

## 快速导航

- 想了解项目全貌 → `architecture.md`，再看 `../README.md`。
- 改熔炼/配方/燃料 → `smelting-engine.md`。
- 改数据库/事务/经济 → `storage-transactions.md`。
- 改菜单/变量/物品守恒 → `gui-render.md`。
- 改配置/语言/权限/软依赖 → `config-integrations.md`。
- 改命令/调度/构建 → `command-platform.md`。
- 排查限制、文档漂移、同步清单 → `known-issues.md`。

## 参考文档（项目内已有）

- `README.md` — 面向用户/管理员的功能总览
- `md/FURNACE_API_AND_ARCHITECTURE.md` — 架构与公开契约
- `md/KNOWN_LIMITATIONS.md` — 已知限制（权威）
- `md/Virtual_Furnace_Design.md` — 设计文档
- `docs/`、`docs-en/` — 中英文用户文档
- `changeLog/CHANGELOG_v1.0.1.md` — 1.0.1 变更
