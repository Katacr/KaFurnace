# config.yml

主配置文件位于：

```text
plugins/KaFurnace/config.yml
```

## 常规设置

```yaml
language: "zh_CN"
engine-interval-ticks: 5
checkpoint-seconds: 30
max-settlements-per-advance: 64
time_format: "yyyy年MM月dd日 HH:mm:ss"
countdown_format: "HH时mm分ss秒"
```

| 配置项 | 说明 | 生效方式 |
|---|---|---|
| `language` | 消息语言，支持 `zh_CN`、`en_US` | `/kf reload` |
| `engine-interval-ticks` | 后台推进和打开界面的刷新 Tick 间隔 | `/kf reload` |
| `checkpoint-seconds` | 完整快照定时保存间隔 | `/kf reload` |
| `max-settlements-per-advance` | 单次推进最多结算轮数 | 重启 |
| `time_format` | 理论完成时刻的显示格式 | `/kf reload` |
| `countdown_format` | 可读时长变量的显示格式 | `/kf reload` |

实际熔炼时间使用绝对时间，不使用 Tick 数量累计。

## 时间格式

`time_format` 使用 Java `DateTimeFormatter` 格式，并按服务器系统时区输出 `{cook_all_finish_time}`。常用标记包括 `yyyy`（年）、`MM`（月）、`dd`（日）、`HH`（24 小时）、`mm`（分钟）和 `ss`（秒）。

`countdown_format` 用于所有 `*_time` 可读时长变量，支持 `d`/`dd`、`H`/`HH`、`m`/`mm`、`s`/`ss`。没有 `d` 时，`H` 是累计小时；包含 `d` 时，小时在 `0..23` 内循环。单引号可把格式字母转为普通文本，两个连续单引号表示一个单引号。无效格式会阻止启动或本次 `/kf reload` 生效。

## SQLite

```yaml
database:
  write_queue_capacity: 256
  type: "sqlite"
  sqlite:
    file_name: "furnaces.db"
```

数据库文件必须位于 `plugins/KaFurnace` 数据目录内。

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

`config-version` 由插件维护，请勿手动修改。配置结构更新时，插件会先创建带结构版本和时间戳的备份，再写入新的默认配置并恢复仍受支持的用户键。

购买、类型切换、等级和解锁价格不在主配置中，请参阅 [upgrades.yml](upgrades.md)。
