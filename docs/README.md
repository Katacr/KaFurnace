---
description: KaFurnace - 支持 SQLite、MySQL、Paper、Folia 和 Spigot 的个人虚拟熔炉插件
---

# 首页

KaFurnace 使用箱子界面提供个人虚拟熔炉。原料、燃料和产物完全保存在插件数据中，不依赖世界里的熔炉方块。

## 主要功能

| 功能 | 说明 |
|---|---|
| 多熔炉 | 系统支持最多 10 座，并可按玩家权限设置实际数量上限 |
| 三种设备 | 支持普通熔炉、高炉和烟熏炉，并隔离各自配方 |
| 后台运行 | 使用绝对时间计算进度，服务器卡顿不会直接拉长熔炼时间 |
| 虚拟存储 | 原料、燃料和产物都保存在虚拟槽位中 |
| 升级事务 | 支持五类等级、三类永久能力，以及 Vault/PlayerPoints 扣款和失败退款 |
| 数据库 | 支持本地 SQLite 和远程 MySQL |
| 自定义界面 | 主菜单、熔炉和升级菜单都使用独立 YAML Layout |
| [PAPI 变量](PlaceholderAPI.md) | UI 可解析 PAPI，并公开 1 到 10 号熔炉的只读状态变量 |
| 双语资源 | 内置简体中文和英文消息及菜单模板 |
| 多平台调度 | 支持 Spigot、Paper 和 Folia |

## 推荐阅读顺序

1. 阅读[快速开始](home/start.md)。
2. 阅读[熔炉使用说明](features/furnaces.md)。
3. 阅读[升级系统](features/upgrades.md)和[升级配置](config/upgrades.md)。
4. 阅读[主配置](config/config.md)和[数据存储](data/storage.md)。
5. 阅读[界面自定义](features/ui.md)。
6. 阅读[权限](perm/permissions.md)，设置玩家组数量、等级、能力和炉型范围。
7. 需要跨插件变量时阅读 [PlaceholderAPI](PlaceholderAPI.md)。

## 功能说明

KaFurnace 支持熔炉购买、类型切换、五类等级和三类永久解锁。每项价格由 `upgrades.yml` 选择 Vault 或 PlayerPoints。不同输入槽共用一套串行熔炼进度；自动配送仅在所有者在线且背包有空间时执行。
