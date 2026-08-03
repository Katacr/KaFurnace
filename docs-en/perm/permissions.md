# Permissions

| Permission | Default | Description |
|---|---|---|
| `kafurnace.use` | All players | Use `/kafurnace`, `/kf`, and personal virtual furnaces |
| `kafurnace.admin` | OP | All administration; includes both granular permissions below |
| `kafurnace.admin.furnace.view` | OP | Inspect upgrade state with administrator `get` |
| `kafurnace.admin.furnace.modify` | OP | Change upgrade state with administrator `set/reset` |

## LuckPerms examples

Grant the administrator group management access:

```bash
/lp group admin permission set kafurnace.admin true
```

Block one group from virtual furnaces:

```bash
/lp group restricted permission set kafurnace.use false
```
