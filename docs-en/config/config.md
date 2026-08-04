# config.yml

The main configuration file is:

```text
plugins/KaFurnace/config.yml
```

## General settings

```yaml
language: "en_US"
engine-interval-ticks: 5
checkpoint-seconds: 30
max-settlements-per-advance: 64
time_format: "yyyy年MM月dd日 HH:mm:ss"
countdown_format: "HH时mm分ss秒"
```

| Setting | Description | Applied by |
|---|---|---|
| `language` | Message language: `zh_CN` or `en_US` | `/kf reload` |
| `engine-interval-ticks` | Background advancement and open-menu refresh interval | `/kf reload` |
| `checkpoint-seconds` | Full snapshot checkpoint interval | `/kf reload` |
| `max-settlements-per-advance` | Maximum cycles completed by one advance | Restart |
| `time_format` | Display format for estimated completion timestamps | `/kf reload` |
| `countdown_format` | Display format for readable duration variables | `/kf reload` |

Actual cooking time uses absolute time rather than counting ticks.

## Time formats

`time_format` uses Java `DateTimeFormatter` syntax and formats `{cook_all_finish_time}` in the server system time zone. Common tokens include `yyyy` (year), `MM` (month), `dd` (day), `HH` (24-hour clock), `mm` (minute), and `ss` (second).

For an English-style display, values such as `yyyy-MM-dd HH:mm:ss` and `HH:mm:ss` can be used.

`countdown_format` controls every readable `*_time` duration variable. It supports `d`/`dd`, `H`/`HH`, `m`/`mm`, and `s`/`ss`. Without a day token, hours are cumulative; with a day token, hours wrap within `0..23`. Single quotes escape token letters as text, and two consecutive quotes produce one quote. An invalid pattern prevents startup or rejects that `/kf reload`.

## SQLite

```yaml
database:
  write_queue_capacity: 256
  type: "sqlite"
  sqlite:
    file_name: "furnaces.db"
```

The database file must remain inside the `plugins/KaFurnace` data folder.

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

Set a strong password for the dedicated account. `sslMode=VERIFY_IDENTITY` verifies both the certificate and host name. Keep it for remote production databases and configure a trusted certificate. Use `sslMode=DISABLED` only for an isolated local test database, never for a public connection.

`write_queue_capacity` limits waiting critical write tasks and has a minimum of 1. Ordinary progress snapshots are coalesced by furnace ID instead of consuming one task every 5 ticks. Fully restart the server after changing `database.type`, the queue capacity, or any connection setting; `/kf reload` does not switch the active connection.

## Automatic updates

`config-version` is managed by KaFurnace and should not be edited. When the configuration structure changes, KaFurnace backs up the old file, writes the new defaults, and restores user values for settings that remain supported.

Purchase, type-switch, level, and unlock prices are not stored in the main config. See [upgrades.yml](upgrades.md).
