# 命令

主命令为 `/kafurnace`，别名为 `/kf`。

## 玩家命令

| 命令 | 说明 |
|---|---|
| `/kf` | 打开个人熔炉主菜单 |
| `/kf open <1-10>` | 按稳定序号快捷打开自己的熔炉；执行前按配置补足尚未领取的初始熔炉 |
| `/kf help` | 显示按权限过滤的帮助 |
| `/kf lang` | 查看当前全局消息语言 |

购买熔炉、切换类型、等级升级和永久解锁都通过主菜单完成，没有绕过价格的玩家文本命令。事务同时遵守[玩家权限限制](permissions.md)，并在扣款前拒绝无权限操作。

## 管理员命令

| 命令 | 说明 |
|---|---|
| `/kf reload` | 重载主配置、`upgrades.yml`、语言和菜单 |
| `/kf lang <zh_CN\|en_US>` | 设置全局消息语言并重载 |
| `/kf ui <zh_CN\|en_US>` | 安装缺失的三份菜单模板，不覆盖已有文件 |
| `/kf admin <玩家名\|UUID> <1-10> open` | 打开并操作指定玩家已经拥有的熔炉 |
| `/kf admin furnace <玩家名\|UUID> <1-10> get` | 查看指定熔炉全部等级和能力 |
| `/kf admin furnace <玩家名\|UUID> <1-10> set <属性> <值>` | 跳过经济强制设置属性并立即保存 |
| `/kf admin furnace <玩家名\|UUID> <1-10> reset <属性>` | 等级恢复为 `1`，能力恢复为 `false` |

可管理属性：

```text
input_slot
fuel_slot
output_slot
fuel_efficiency
smelting_speed
offline_smelting
auto_output_delivery
completion_notification
```

前五项的值为 `1..6`，后三项为 `true` 或 `false`。降低槽位等级会锁住仍有物品的槽位时，操作会被拒绝。玩家名只能解析 Bukkit 已知的历史玩家；UUID 可直接使用。管理员代开不会创建熔炉，并且目标玩家离线时仍遵守该熔炉的离线熔炼设置；管理员可对虚拟物品槽执行与所有者相同的放入和提取操作。

数据库类型、连接项、写队列容量和 `max-settlements-per-advance` 需要完整重启后生效。
