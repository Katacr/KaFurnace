# 权限

| 权限 | 默认 | 说明 |
|---|---|---|
| `kafurnace.use` | 所有玩家 | 使用 `/kafurnace`、`/kf` 和个人虚拟熔炉 |
| `kafurnace.admin` | OP | 全部管理功能；包含下面两个细分权限 |
| `kafurnace.admin.furnace.view` | OP | 使用管理员 `get` 查看升级状态 |
| `kafurnace.admin.furnace.modify` | OP | 使用管理员 `set/reset` 修改升级状态 |

## LuckPerms 示例

给管理员组管理权限：

```bash
/lp group admin permission set kafurnace.admin true
```

禁止某个组使用虚拟熔炉：

```bash
/lp group restricted permission set kafurnace.use false
```
