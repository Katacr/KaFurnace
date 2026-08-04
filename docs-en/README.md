---
description: KaFurnace - Personal virtual furnaces for SQLite, MySQL, Paper, Folia, and Spigot
---

# Home

KaFurnace provides personal virtual furnaces through chest menus. Input, fuel, and output are stored entirely in plugin data and are not tied to furnace blocks in the world.

## Main features

| Feature | Description |
|---|---|
| Multiple furnaces | The system supports up to 10, with an effective per-player permission limit |
| Three appliance types | Furnace, blast furnace, and smoker recipes are kept separate |
| Background processing | Absolute time is used so server lag does not directly extend cooking time |
| Virtual storage | Input, fuel, and output stay in virtual slots |
| Upgrade transactions | Five level upgrades, three permanent abilities, Vault/PlayerPoints payments, and failure refunds |
| Databases | Local SQLite and remote MySQL are supported |
| Custom menus | Main, furnace, and upgrade menus use independent YAML layouts |
| [PAPI placeholders](PlaceholderAPI.md) | UI text can use PAPI and exposes read-only data for furnaces 1 through 10 |
| Bilingual resources | Built-in Simplified Chinese and English messages and menu templates |
| Platform scheduling | Spigot, Paper, and Folia are supported |

## Recommended reading order

1. Read [Getting Started](home/start.md).
2. Read [Using Furnaces](features/furnaces.md).
3. Read the [Upgrade System](features/upgrades.md) and [upgrade configuration](config/upgrades.md).
4. Read the [main configuration](config/config.md) and [Data Storage](data/storage.md).
5. Read [UI Customization](features/ui.md).
6. Read [Permissions](perm/permissions.md) to configure group limits for furnaces, levels, abilities, and types.
7. Read [PlaceholderAPI](PlaceholderAPI.md) when integrating with other plugins.

## Feature overview

KaFurnace supports furnace purchases, type switches, five level upgrades, and three permanent abilities. Every price selects Vault or PlayerPoints in `upgrades.yml`. Multiple input slots share one ordered cooking process; automatic delivery runs only while the owner is online and has inventory space.
