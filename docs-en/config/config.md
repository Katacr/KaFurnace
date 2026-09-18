# config.yml

The main configuration file is:

```text
plugins/KaFurnace/config.yml
```

## General settings

```yaml
language: "en_US"
initial-furnace-count: 1
engine-interval-ticks: 5
checkpoint-seconds: 30
max-settlements-per-advance: 64
cross-server:
  enabled: false
time_format: "yyyy-MM-dd HH:mm:ss"
countdown_format:
  day: d
  hour: h
  minute: m
  second: s
```

| Setting | Description | Applied by |
|---|---|---|
| `language` | Message language: `zh_CN` or `en_US` | `/kf reload` |
| `initial-furnace-count` | Number of regular furnaces granted on first use, from `0..10` | After `/kf reload`, for players not yet topped up |
| `engine-interval-ticks` | Background advancement and open-menu refresh interval | `/kf reload` |
| `checkpoint-seconds` | Full snapshot checkpoint interval | `/kf reload` |
| `max-settlements-per-advance` | Maximum cycles completed by one advance | Restart |
| `cross-server.enabled` | Enable cross-server sync for backends sharing one database | Restart |
| `time_format` | Display format for estimated completion timestamps | `/kf reload` |
| `countdown_format.day` | Literal unit appended to a day value | `/kf reload` |
| `countdown_format.hour` | Literal unit appended to an hour value | `/kf reload` |
| `countdown_format.minute` | Literal unit appended to a minute value | `/kf reload` |
| `countdown_format.second` | Literal unit appended to seconds and zero duration | `/kf reload` |

Actual cooking time uses absolute time rather than counting ticks.

`initial-furnace-count` defaults to `1`, preserving the free first furnace behavior. Setting it to `0` disables automatic creation, so the player must buy furnace 1 at `furnace_purchase.prices.1`. Raising the value tops a player up the next time they open the main menu or use `/kf open`; lowering it never removes existing furnaces. The grant is capped by the player's `kafurnace.limit.furnaces.<1-10>` permission limit.

## Time formats

`time_format` uses Java `DateTimeFormatter` syntax and formats `{cook_all_finish_time}` in the server system time zone. Common tokens include `yyyy` (year), `MM` (month), `dd` (day), `HH` (24-hour clock), `mm` (minute), and `ss` (second).

`countdown_format` controls every readable `*_time` duration variable. KaFurnace joins day, hour, minute, and second units in that order and omits units whose value is zero. For example, `90061000` milliseconds becomes `1d1h1m1s`, `3600000` milliseconds becomes `1h`, and `60000` milliseconds becomes `1m`. When all four values are zero, the `second` unit renders `0s` instead of an empty value.

Each child value is literal unit text, not a numeric placeholder or format pattern. KaFurnace prepends an unpadded decimal integer automatically, so `hour: h` renders `1h`, never `01h`. Setting `day: " days"` renders `1 days`; every letter in `days` remains ordinary text and is never parsed again. Days are cumulative, hours stay within `0..23`, and minutes and seconds stay within `0..59`. An empty unit prevents startup or rejects that `/kf reload`.

## SQLite

```yaml
database:
  write_queue_capacity: 256
  type: "sqlite"
  sqlite:
    file_name: "furnaces.db"
```

The database file must remain inside the `plugins/KaFurnace` data folder. SQLite runs with `journal_mode=WAL` and `synchronous=FULL`: every acknowledged transaction is synced to disk, reducing data loss on host power loss at the cost of slower writes. Use MySQL when you need higher write throughput.

## Cross-server sync

```yaml
cross-server:
  enabled: false
```

When several backend servers form a network through a proxy and share one database, set `cross-server.enabled: true` on every backend and fully restart. When enabled:

- startup no longer loads every player; a player's furnaces load by UUID on join/transfer-in;
- on quit/transfer-out the data is written back on an asynchronous thread and released, without blocking the server main thread, and is handed over to the target backend through the shared database;
- background advancement and checkpoints only touch players currently owned by this backend; admin viewing/managing of offline players loads on demand;
- closing a furnace view and player quit submit that player's snapshots promptly, while plugin unload / shutdown blocks until the write completes.

A player is only ever on one backend at a time, so no distributed lock is needed. With the switch disabled, the single-server behavior is kept: load everything at startup and only pause on quit. Changing this switch requires a full restart.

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

`config-version` is managed by KaFurnace and should not be edited. When the configuration structure changes, KaFurnace backs up the old file, writes the new defaults, and restores only user values whose paths and node types remain compatible. The former scalar `countdown_format` cannot be split into four units without ambiguity, so that upgrade keeps the old file as a backup and uses the new unit defaults.

Purchase, type-switch, level, and unlock prices are not stored in the main config. See [upgrades.yml](upgrades.md).
