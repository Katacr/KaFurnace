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
```

| 配置项 | 说明 | 生效方式 |
|---|---|---|
| `language` | 消息语言，支持 `zh_CN`、`en_US` | `/kf reload` |
| `engine-interval-ticks` | 后台推进和打开界面的刷新 Tick 间隔 | `/kf reload` |
| `checkpoint-seconds` | 完整快照定时保存间隔 | `/kf reload` |
| `max-settlements-per-advance` | 单次推进最多结算轮数 | 重启 |

实际熔炼时间使用绝对时间，不使用 Tick 数量累计。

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

发布前必须为专用账号设置强密码。`sslMode=VERIFY_IDENTITY` 会验证证书和主机名；远程生产数据库应保留该设置并配置受信任证书。只有本机隔离测试库可临时使用 `sslMode=DISABLED`，不要用于公网连接。

`write_queue_capacity` 限制等待中的关键写任务数量，最小值为 1。普通进度快照按熔炉 ID 合并，不会为每次 5 Tick 刷新各占一个队列任务。修改 `database.type`、队列容量或任何数据库连接项后必须完整重启服务器；`/kf reload` 不会切换活动连接。

## 自动更新

`config-version` 首发为 `1`，由插件维护，请勿手动修改。未来配置结构更新时，插件会先创建带版本和时间戳的备份，再写入新默认配置并恢复仍受支持的用户键。

购买、类型切换、等级和解锁价格不在主配置中，请参阅 [upgrades.yml](upgrades.md)。
