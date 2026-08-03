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
```

| Setting | Description | Applied by |
|---|---|---|
| `language` | Message language: `zh_CN` or `en_US` | `/kf reload` |
| `engine-interval-ticks` | Background advancement and open-menu refresh interval | `/kf reload` |
| `checkpoint-seconds` | Full snapshot checkpoint interval | `/kf reload` |
| `max-settlements-per-advance` | Maximum cycles completed by one advance | Restart |

Actual cooking time uses absolute time rather than counting ticks.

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

Set a strong password for the dedicated account before release. `sslMode=VERIFY_IDENTITY` verifies both the certificate and host name. Keep it for remote production databases and configure a trusted certificate. Use `sslMode=DISABLED` only for an isolated local test database, never for a public connection.

`write_queue_capacity` limits waiting critical write tasks and has a minimum of 1. Ordinary progress snapshots are coalesced by furnace ID instead of consuming one task every 5 ticks. Fully restart the server after changing `database.type`, the queue capacity, or any connection setting; `/kf reload` does not switch the active connection.

## Automatic updates

The initial release uses `config-version: 1`. It is managed by KaFurnace and should not be edited. For future structure changes, KaFurnace backs up the old file, writes the new defaults, and restores user values for settings that are still supported.

Purchase, type-switch, level, and unlock prices are not stored in the main config. See [upgrades.yml](upgrades.md).
