# KaFurnace v1.0.1 更新日志

## 版本信息

- **版本号**: 1.0.1
- **发布日期**: 待定

---

## 中文

### 可读倒计时显示优化

- `countdown_format` 调整为 `day`、`hour`、`minute`、`second` 四个单位文本：

```yaml
countdown_format:
  day: 天
  hour: 时
  minute: 分
  second: 秒
```

- 数值由插件自动添加且不补前导零，例如 `1时` 不再显示为 `01时`。
- 四个配置值均按普通文字处理，不再解析 `d`、`H`、`m`、`s` 等格式字符；例如 `day: " days"` 会直接显示为 `1 days`。
- 天、时、分、秒中数值为 `0` 的区间会被省略：`1天1时1分1秒`、`1时`、`1分1秒` 和 `1分` 均可按实际时长显示。
- 完全为零时使用 `second` 单位显示 `0秒`，避免 UI 或 PlaceholderAPI 返回空文本。
- 剩余时间继续向上取整到整数秒，已用时间和总时间继续向下取整。

### 配置升级

- 主配置结构版本升级为 `3`。
- 新增 `initial-furnace-count`，允许把玩家免费初始熔炉数量设置为 `0..10`；主配置版本继续使用 `3`。
- 设置为 `0` 时第一座熔炉需要购买，并按 `upgrades.yml` 的 `furnace_purchase.prices.1` 收费。
- `upgrades.yml` 的独立配置版本升级为 `2`；旧文件会自动补入一级价格，已有价格不会被覆盖。
- 从 `1.0.0` 升级时，插件会先创建 `config_v2_backup_<时间戳>.yml`，再写入新版默认配置。
- 旧版字符串型 `countdown_format` 无法无歧义地转换为四个单位，因此不会覆盖新版配置节；其他名称和节点类型仍兼容的用户配置会继续保留。

### 菜单模板同步

- 英文升级菜单为原料槽、燃料槽和产物槽补充容量说明，并统一最高等级文本。
- 中英文熔炉菜单的燃料状态 Lore 可显示 `{fuel_sufficient_for_all_input}`，用于判断当前全部燃料能否完成全部有效原料。
- 已存在的外部 `ui/*.yml` 不会被覆盖；需要上述新提示时，可手动同步对应 Lore。

---

## English

## Version Information

- **Version**: 1.0.1
- **Release Date**: TBD

---

### Readable Countdown Display

- `countdown_format` now contains four literal unit values: `day`, `hour`, `minute`, and `second`.

```yaml
countdown_format:
  day: d
  hour: h
  minute: m
  second: s
```

- KaFurnace prepends the numeric value automatically without leading-zero padding, so one hour is displayed as `1h`, never `01h`.
- Every configured unit is treated as literal text. Letters such as `d`, `H`, `m`, and `s` are no longer parsed as format tokens; for example, `day: " days"` renders `1 days` directly.
- Zero-valued day, hour, minute, and second sections are omitted, allowing values such as `1d1h1m1s`, `1h`, `1m1s`, and `1m`.
- A completely zero duration uses the `second` unit and renders `0s` instead of returning empty text to a UI or PlaceholderAPI request.
- Remaining durations continue to round up to whole seconds, while elapsed and total durations continue to round down.

### Configuration Upgrade

- The main configuration schema is now version `3`.
- Added `initial-furnace-count` for `0..10` free starting furnaces; the main configuration remains at schema version `3`.
- With a value of `0`, furnace 1 must be purchased at `upgrades.yml -> furnace_purchase.prices.1`.
- The independent `upgrades.yml` schema is now version `2`; old files receive the missing level-1 price without overwriting existing prices.
- When upgrading from `1.0.0`, KaFurnace first creates `config_v2_backup_<timestamp>.yml` and then writes the new defaults.
- The former scalar `countdown_format` cannot be converted into four units without ambiguity, so it does not overwrite the new section. Other user settings whose paths and node types remain compatible are preserved.

### Menu Template Synchronization

- The English upgrade menu now includes capacity descriptions for input, fuel, and output slots and uses consistent maximum-level wording.
- The fuel-status lore in both language templates can display `{fuel_sufficient_for_all_input}` to show whether all available fuel can finish all valid input.
- Existing external `ui/*.yml` files are not overwritten. Add the new lore manually when the additional status text is desired.

---

## Upgrade Guide

### Upgrading from 1.0.0 to 1.0.1

1. Stop the server and back up the KaFurnace data folder and database.
2. Replace the plugin JAR with `KaFurnace-1.0.1.jar`.
3. Fully restart the server. KaFurnace will back up and upgrade `config.yml` automatically.
4. Review `initial-furnace-count` and `furnace_purchase.prices.1`, then adjust the free count and first-furnace price as needed.
5. Review the new `countdown_format.day/hour/minute/second` values and adjust the literal units as needed.
6. Existing external UI files remain unchanged. Manually add the new lore entries if required, then run `/kf reload`.
