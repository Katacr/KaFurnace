# config.yml

主配置文件位于：

```text
plugins/KaFurnace/config.yml
```

## 常规设置

```yaml
language: "zh_CN"
initial-furnace-count: 1
engine-interval-ticks: 5
checkpoint-seconds: 30
max-settlements-per-advance: 64
cross-server:
  enabled: false
time_format: "yyyy年MM月dd日 HH:mm:ss"
countdown_format:
  day: 天
  hour: 时
  minute: 分
  second: 秒
```

| 配置项 | 说明 | 生效方式 |
|---|---|---|
| `language` | 消息语言，支持 `zh_CN`、`en_US` | `/kf reload` |
| `initial-furnace-count` | 玩家首次使用时免费补足的普通熔炉数量，范围 `0..10` | `/kf reload` 后对尚未补足的玩家生效 |
| `engine-interval-ticks` | 后台推进和打开界面的刷新 Tick 间隔 | `/kf reload` |
| `checkpoint-seconds` | 完整快照定时保存间隔 | `/kf reload` |
| `max-settlements-per-advance` | 单次推进最多结算轮数 | 重启 |
| `cross-server.enabled` | 是否启用多子服共享数据库的跨服同步 | 重启 |
| `time_format` | 理论完成时刻的显示格式 | `/kf reload` |
| `countdown_format.day` | 天数后显示的单位文本 | `/kf reload` |
| `countdown_format.hour` | 小时数后显示的单位文本 | `/kf reload` |
| `countdown_format.minute` | 分钟数后显示的单位文本 | `/kf reload` |
| `countdown_format.second` | 秒数及零时长后显示的单位文本 | `/kf reload` |

实际熔炼时间使用绝对时间，不使用 Tick 数量累计。

`initial-furnace-count` 默认为 `1`，保持首次使用免费获得一座熔炉的行为。设置为 `0` 时不会自动创建第一座熔炉，玩家必须在主菜单按 `furnace_purchase.prices.1` 购买。提高此值只会在玩家下次打开主菜单或使用 `/kf open` 时免费补足，降低此值不会删除已有熔炉；实际补足数量不会超过玩家的 `kafurnace.limit.furnaces.<1-10>` 权限上限。

## 时间格式

`time_format` 使用 Java `DateTimeFormatter` 格式，并按服务器系统时区输出 `{cook_all_finish_time}`。常用标记包括 `yyyy`（年）、`MM`（月）、`dd`（日）、`HH`（24 小时）、`mm`（分钟）和 `ss`（秒）。

`countdown_format` 用于所有 `*_time` 可读时长变量。插件按天、时、分、秒依次拼接，只显示数值不为 `0` 的区间；例如 `90061000` 毫秒显示为 `1天1时1分1秒`，`3600000` 毫秒只显示 `1时`，`60000` 毫秒只显示 `1分`。四个区间都为零时使用 `second` 输出 `0秒`，不会返回空文本。

四个子键都是按原样显示的单位文本，不包含数值占位符或格式标记。插件自动在单位前添加十进制整数且不补前导零，例如 `hour: 时` 输出 `1时` 而不是 `01时`。配置为 `day: " days"` 时会输出 `1 days`，其中 `d`、`a`、`y`、`s` 都只是普通文字，不会被再次解析。天数累计增长，小时固定为 `0..23`，分钟和秒固定为 `0..59`。空单位会阻止启动，或拒绝本次 `/kf reload`。

## SQLite

```yaml
database:
  write_queue_capacity: 256
  type: "sqlite"
  sqlite:
    file_name: "furnaces.db"
```

数据库文件必须位于 `plugins/KaFurnace` 数据目录内。SQLite 使用 `journal_mode=WAL` 和 `synchronous=FULL`：每个已确认事务都会同步落盘，降低主机断电时的数据丢失风险，代价是写入变慢。对写入延迟敏感的场景请改用 MySQL。

## 跨服同步

```yaml
cross-server:
  enabled: false
```

多个子服通过代理组成群组并共享同一数据库时，把每个子服的 `cross-server.enabled` 设为 `true` 并完整重启。启用后：

- 启动不再加载全部玩家，玩家登录/转入时按 UUID 从数据库加载其熔炉；
- 玩家退出/转出时在异步线程写回并释放内存，不阻塞服务器主线程，数据经同一数据库交接给目标子服；
- 后台推进与检查点只处理本服当前持有的玩家，管理员查看/代管离线玩家时按需加载；
- 关闭熔炉界面、玩家退出会及时提交该玩家快照，插件卸载/关服时阻塞写回。

玩家同一时刻只处于一个子服，因此无需分布式锁。未启用时保持单服行为：启动加载全部、退出仅暂停。修改该开关必须完整重启服务器。

## MySQL

```yaml
database:
  write_queue_capacity: 256
  type: "mysql"
  mysql:
    host: "localhost"
    port: 3306
    database: "kafurnace"
    username: "kafurnace"
    password: ""
    params: "?sslMode=VERIFY_IDENTITY&serverTimezone=UTC&useUnicode=true&characterEncoding=UTF-8&connectTimeout=3000&socketTimeout=5000"
```

必须为专用账号设置强密码。`sslMode=VERIFY_IDENTITY` 会验证证书和主机名；远程生产数据库应保留该设置并配置受信任证书。只有本机隔离测试库可临时使用 `sslMode=DISABLED`，不要用于公网连接。

`write_queue_capacity` 限制等待中的关键写任务数量，最小值为 1。普通进度快照按熔炉 ID 合并，不会为每次 5 Tick 刷新各占一个队列任务。修改 `database.type`、队列容量或任何数据库连接项后必须完整重启服务器；`/kf reload` 不会切换活动连接。

## 自动更新

`config-version` 由插件维护，请勿手动修改。配置结构更新时，插件会先创建带结构版本和时间戳的备份，再写入新的默认配置，并只恢复名称和节点类型都兼容的用户键。由字符串型 `countdown_format` 升级到四个单位子键时，旧字符串无法无损拆分，因此插件保留旧配置备份并采用新版单位默认值。

购买、类型切换、等级和解锁价格不在主配置中，请参阅 [upgrades.yml](upgrades.md)。
