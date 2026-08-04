package org.katacr.kafurnace.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.katacr.kafurnace.KaFurnacePlugin;
import org.katacr.kafurnace.config.FurnaceUiConfigService.InstallResult;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.inventory.FurnaceNavigationController;
import org.katacr.kafurnace.inventory.FurnaceNavigationController.DirectOpenResult;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService;
import org.katacr.kafurnace.upgrade.UpgradeTransactionService.Result;

/** 实现熔炉快捷打开、主菜单、帮助、语言、管理和安全重载命令。 */
public final class KaFurnaceCommand implements CommandExecutor, TabCompleter {
    private static final List<String> LOCALES = List.of("zh_CN", "en_US");
    private static final List<String> FURNACE_INDICES = java.util.stream.IntStream
            .rangeClosed(1, 10)
            .mapToObj(Integer::toString)
            .toList();

    private final KaFurnacePlugin plugin;
    private final FurnaceNavigationController navigation;
    private final MessageService messages;
    private final UpgradeTransactionService upgrades;

    /** 创建连接插件生命周期和主菜单的命令处理器。 */
    public KaFurnaceCommand(
            KaFurnacePlugin plugin,
            FurnaceNavigationController navigation,
            MessageService messages
    ) {
        this(plugin, navigation, messages, null);
    }

    /** 创建额外支持管理员升级状态检查和强制设置的命令处理器。 */
    public KaFurnaceCommand(
            KaFurnacePlugin plugin,
            FurnaceNavigationController navigation,
            MessageService messages,
            UpgradeTransactionService upgrades
    ) {
        this.plugin = plugin;
        this.navigation = navigation;
        this.messages = messages;
        this.upgrades = upgrades;
    }

    /** 分派主菜单和管理子命令。 */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            openMain(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "help" -> sendHelp(sender);
            case "open" -> openFurnace(sender, args);
            case "reload" -> reload(sender);
            case "lang" -> language(sender, args);
            case "ui" -> installUi(sender, args);
            case "admin" -> admin(sender, args);
            default -> sender.sendMessage(messages.colored("command.unknown", "label", label));
        }
        return true;
    }

    /** 打开主菜单；UI 尚未初始化时提供权限隔离的引导。 */
    private void openMain(CommandSender sender) {
        Player player = menuPlayer(sender);
        if (player == null) {
            return;
        }
        navigation.openMain(player);
    }

    /** 按一基稳定序号快捷打开命令发送者自己的熔炉。 */
    private void openFurnace(CommandSender sender, String[] args) {
        if (args.length != 2) {
            sender.sendMessage(messages.colored("command.open.usage"));
            return;
        }
        int furnaceIndex = parseFurnaceIndex(args[1]);
        if (furnaceIndex < 1) {
            sender.sendMessage(messages.colored("command.open.usage"));
            return;
        }
        Player player = menuPlayer(sender);
        if (player == null) {
            return;
        }
        sendOpenFailure(sender, navigation.openOwnedFurnace(player, furnaceIndex), false);
    }

    /** 校验菜单只能由玩家在 UI 已初始化后打开。 */
    private Player menuPlayer(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.colored("command.player-only"));
            return null;
        }
        if (!plugin.isUiInstalled()) {
            if (sender.hasPermission("kafurnace.admin")) {
                sendUiPrompt(player);
            } else {
                sender.sendMessage(messages.colored("command.ui-init.waiting-admin"));
            }
            return null;
        }
        return player;
    }

    /** 向管理员发送两个不会覆盖现有文件的可点击模板安装按钮。 */
    private void sendUiPrompt(Player player) {
        player.sendMessage(messages.colored("command.ui-init.prompt"));
        TextComponent chinese = new TextComponent(messages.colored("command.ui-init.zh-button"));
        chinese.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kf ui zh_CN"));
        TextComponent separator = new TextComponent("  ");
        TextComponent english = new TextComponent(messages.colored("command.ui-init.en-button"));
        english.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kf ui en_US"));
        player.spigot().sendMessage(chinese, separator, english);
    }

    /** 安装所选语言的缺失菜单并立即重载运行时布局。 */
    private void installUi(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 2 || !LOCALES.contains(args[1])) {
            sender.sendMessage(messages.colored("command.ui-init.usage"));
            return;
        }
        boolean firstInitialization = !plugin.isUiInstalled();
        InstallResult result = plugin.installUi(args[1]);
        if (!result.success()) {
            sender.sendMessage(messages.colored("command.ui-init.failed", "error", result.error()));
            return;
        }
        boolean reloaded = firstInitialization
                ? plugin.setLanguage(args[1])
                : plugin.reloadRuntime();
        if (!reloaded) {
            sender.sendMessage(messages.colored("command.reload.failed"));
            return;
        }
        sender.sendMessage(messages.colored(
                "command.ui-init.success",
                "locale", result.locale(),
                "count", Integer.toString(result.copied())
        ));
        if (sender instanceof Player player) {
            navigation.openMain(player);
        }
    }

    /** 重载配置、语言、UI 和受配置控制的调度任务。 */
    private void reload(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        sender.sendMessage(messages.colored(
                plugin.reloadRuntime() ? "command.reload.success" : "command.reload.failed"
        ));
    }

    /** 显示或设置服务器全局消息语言，不覆盖外部 UI 文本。 */
    private void language(CommandSender sender, String[] args) {
        if (args.length == 1) {
            sender.sendMessage(messages.colored(
                    "command.lang.current", "locale", plugin.currentLanguage()
            ));
            return;
        }
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 2 || !LOCALES.contains(args[1])) {
            sender.sendMessage(messages.colored("command.lang.usage"));
            return;
        }
        if (!plugin.setLanguage(args[1])) {
            sender.sendMessage(messages.colored("command.lang.failed"));
            return;
        }
        sender.sendMessage(messages.colored("command.lang.success", "locale", args[1]));
    }

    /** 发送按权限过滤的命令帮助。 */
    private void sendHelp(CommandSender sender) {
        sender.sendMessage(messages.colored("command.help.header"));
        sender.sendMessage(messages.colored("command.help.open"));
        sender.sendMessage(messages.colored("command.help.open-index"));
        sender.sendMessage(messages.colored("command.help.lang-view"));
        if (sender.hasPermission("kafurnace.admin")) {
            sender.sendMessage(messages.colored("command.help.reload"));
            sender.sendMessage(messages.colored("command.help.lang-set"));
            sender.sendMessage(messages.colored("command.help.ui"));
        }
        if (hasPermission(sender, "kafurnace.admin.furnace.open")) {
            sender.sendMessage(messages.colored("command.help.admin-open"));
        }
        if (hasPermission(sender, "kafurnace.admin.furnace.view")
                || hasPermission(sender, "kafurnace.admin.furnace.modify")) {
            sender.sendMessage(messages.colored("command.help.admin"));
        }
    }

    /** 分派管理员熔炉状态读取、强制设置和属性重置命令。 */
    private void admin(CommandSender sender, String[] args) {
        if (args.length > 1 && !args[1].equalsIgnoreCase("furnace")) {
            adminOpen(sender, args);
            return;
        }
        if (upgrades == null || args.length < 5 || !args[1].equalsIgnoreCase("furnace")) {
            sender.sendMessage(messages.colored("command.admin.usage"));
            return;
        }
        String operation = args[4].toLowerCase(Locale.ROOT);
        if (!operation.equals("get") && !operation.equals("set") && !operation.equals("reset")) {
            sender.sendMessage(messages.colored("command.admin.usage"));
            return;
        }
        String permission = operation.equals("get")
                ? "kafurnace.admin.furnace.view"
                : "kafurnace.admin.furnace.modify";
        if (!requirePermission(sender, permission)) {
            return;
        }
        UUID ownerId = resolvePlayerId(args[2]);
        int furnaceIndex = parseFurnaceIndex(args[3]);
        if (ownerId == null || furnaceIndex < 1) {
            sender.sendMessage(messages.colored("command.admin.invalid-target"));
            return;
        }
        if (operation.equals("get")) {
            if (args.length != 5) {
                sender.sendMessage(messages.colored("command.admin.usage"));
                return;
            }
            inspect(sender, ownerId, furnaceIndex);
            return;
        }
        if ((operation.equals("set") && args.length != 7)
                || (operation.equals("reset") && args.length != 6)) {
            sender.sendMessage(messages.colored("command.admin.usage"));
            return;
        }
        String property = args[5];
        String value = operation.equals("reset") ? null : args[6];
        applyAdminChange(sender, ownerId, furnaceIndex, property, value);
    }

    /** 让具备专用权限的管理员打开任意现有玩家熔炉。 */
    private void adminOpen(CommandSender sender, String[] args) {
        if (args.length != 4 || !args[3].equalsIgnoreCase("open")) {
            sender.sendMessage(messages.colored("command.admin.open-usage"));
            return;
        }
        if (!requirePermission(sender, "kafurnace.admin.furnace.open")) {
            return;
        }
        UUID ownerId = resolvePlayerId(args[1]);
        int furnaceIndex = parseFurnaceIndex(args[2]);
        if (ownerId == null || furnaceIndex < 1) {
            sender.sendMessage(messages.colored("command.admin.invalid-target"));
            return;
        }
        Player viewer = menuPlayer(sender);
        if (viewer == null) {
            return;
        }
        DirectOpenResult result = navigation.openFurnace(viewer, ownerId, furnaceIndex);
        if (result == DirectOpenResult.SUCCESS) {
            sender.sendMessage(messages.colored(
                    "command.admin.opened",
                    "player", ownerId.toString(),
                    "index", Integer.toString(furnaceIndex)
            ));
            return;
        }
        sendOpenFailure(sender, result, true);
    }

    /** 把直接打开失败转换为玩家或管理员对应的本地化消息。 */
    private void sendOpenFailure(CommandSender sender, DirectOpenResult result, boolean administrator) {
        if (result == DirectOpenResult.NOT_FOUND) {
            sender.sendMessage(messages.colored(
                    administrator ? "command.admin.not-found" : "command.furnace-not-found"
            ));
        } else if (result == DirectOpenResult.PERSISTENCE_FAILED) {
            sender.sendMessage(messages.colored("command.persistence-failed"));
        }
    }

    /** 输出一座熔炉全部五类等级和三类永久能力。 */
    private void inspect(CommandSender sender, UUID ownerId, int furnaceIndex) {
        FurnaceSnapshot snapshot = upgrades.inspect(ownerId, furnaceIndex).orElse(null);
        if (snapshot == null) {
            sender.sendMessage(messages.colored("command.admin.not-found"));
            return;
        }
        FurnaceUpgradeState state = snapshot.upgrades();
        sender.sendMessage(messages.colored(
                "command.admin.get",
                "player", ownerId.toString(),
                "index", Integer.toString(furnaceIndex),
                "input_slot", Integer.toString(state.inputSlotLevel()),
                "fuel_slot", Integer.toString(state.fuelSlotLevel()),
                "output_slot", Integer.toString(state.outputSlotLevel()),
                "fuel_efficiency", Integer.toString(state.fuelEfficiencyLevel()),
                "smelting_speed", Integer.toString(state.smeltingSpeedLevel()),
                "offline_smelting", Boolean.toString(state.offlineSmeltingEnabled()),
                "auto_output_delivery", Boolean.toString(state.autoOutputDeliveryEnabled()),
                "completion_notification", Boolean.toString(state.completionNotificationEnabled())
        ));
    }

    /** 解析属性类型并通过无扣款事务执行管理员设置或重置。 */
    private void applyAdminChange(
            CommandSender sender,
            UUID ownerId,
            int furnaceIndex,
            String property,
            String value
    ) {
        FurnaceUpgradeType levelType = FurnaceUpgradeType.parse(property);
        FurnaceUnlockType unlockType = FurnaceUnlockType.parse(property);
        Result result;
        String appliedValue;
        if (levelType != null) {
            Integer level = value == null ? 1 : parseInteger(value);
            if (level == null) {
                sender.sendMessage(messages.colored("command.admin.invalid-value"));
                return;
            }
            appliedValue = Integer.toString(level);
            result = upgrades.adminSetLevel(
                    ownerId, furnaceIndex, levelType, level, System.currentTimeMillis()
            );
        } else if (unlockType != null) {
            Boolean enabled = value == null ? Boolean.FALSE : parseBoolean(value);
            if (enabled == null) {
                sender.sendMessage(messages.colored("command.admin.invalid-value"));
                return;
            }
            appliedValue = Boolean.toString(enabled);
            result = upgrades.adminSetUnlock(
                    ownerId, furnaceIndex, unlockType, enabled, System.currentTimeMillis()
            );
        } else {
            sender.sendMessage(messages.colored("command.admin.invalid-property"));
            return;
        }
        if (result.status() == UpgradeTransactionService.Status.SUCCESS) {
            sender.sendMessage(messages.colored(
                    "command.admin.success",
                    "player", ownerId.toString(),
                    "index", Integer.toString(furnaceIndex),
                    "property", property.toLowerCase(Locale.ROOT),
                    "value", appliedValue
            ));
            return;
        }
        String key = switch (result.status()) {
            case NOT_FOUND -> "command.admin.not-found";
            case INVALID_VALUE -> "command.admin.invalid-value";
            case LOCKED_SLOT_NOT_EMPTY -> "command.admin.locked-slot-not-empty";
            case PERSISTENCE_FAILED -> "command.persistence-failed";
            default -> "command.admin.failed";
        };
        sender.sendMessage(messages.colored(key));
    }

    /** 把 UUID 或 Bukkit 已知玩家名解析为所有者 UUID。 */
    private UUID resolvePlayerId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                if (player.getName() != null && player.getName().equalsIgnoreCase(value)) {
                    return player.getUniqueId();
                }
            }
            return null;
        }
    }

    /** 解析一到十的熔炉稳定序号。 */
    private int parseFurnaceIndex(String value) {
        Integer parsed = parseInteger(value);
        return parsed != null && parsed >= 1 && parsed <= 10 ? parsed : -1;
    }

    /** 解析不抛出异常的十进制整数。 */
    private Integer parseInteger(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /** 严格解析 true 或 false，其他值返回 null。 */
    private Boolean parseBoolean(String value) {
        if (value.equalsIgnoreCase("true")) return Boolean.TRUE;
        if (value.equalsIgnoreCase("false")) return Boolean.FALSE;
        return null;
    }

    /** 校验管理权限并发送统一拒绝消息。 */
    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission("kafurnace.admin")) {
            return true;
        }
        sender.sendMessage(messages.colored("command.no-permission"));
        return false;
    }

    /** 校验一个细分管理权限，并兼容总管理权限。 */
    private boolean requirePermission(CommandSender sender, String permission) {
        if (hasPermission(sender, permission)) {
            return true;
        }
        sender.sendMessage(messages.colored("command.no-permission"));
        return false;
    }

    /** 判断发送者是否拥有细分管理权限或总管理权限。 */
    private boolean hasPermission(CommandSender sender, String permission) {
        return sender.hasPermission(permission) || sender.hasPermission("kafurnace.admin");
    }

    /** 返回权限过滤后的子命令和语言补全。 */
    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        if (args.length == 1) {
            List<String> values = new ArrayList<>(List.of("help", "lang", "open"));
            if (sender.hasPermission("kafurnace.admin")) {
                values.add("reload");
                values.add("ui");
            }
            if (hasPermission(sender, "kafurnace.admin.furnace.open")
                    || hasPermission(sender, "kafurnace.admin.furnace.view")
                    || hasPermission(sender, "kafurnace.admin.furnace.modify")) {
                values.add("admin");
            }
            return match(values, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("open")) {
            return match(FURNACE_INDICES, args[1]);
        }
        if (args.length == 2
                && (args[0].equalsIgnoreCase("lang") || args[0].equalsIgnoreCase("ui"))
                && sender.hasPermission("kafurnace.admin")) {
            return match(LOCALES, args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("admin")) {
            List<String> values = new ArrayList<>();
            if (hasPermission(sender, "kafurnace.admin.furnace.view")
                    || hasPermission(sender, "kafurnace.admin.furnace.modify")) {
                values.add("furnace");
            }
            if (hasPermission(sender, "kafurnace.admin.furnace.open")) {
                values.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
            }
            return match(values, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("furnace")
                && (hasPermission(sender, "kafurnace.admin.furnace.view")
                || hasPermission(sender, "kafurnace.admin.furnace.modify"))) {
            return match(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("admin")
                && hasPermission(sender, "kafurnace.admin.furnace.open")) {
            return match(FURNACE_INDICES, args[2]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("furnace")
                && (hasPermission(sender, "kafurnace.admin.furnace.view")
                || hasPermission(sender, "kafurnace.admin.furnace.modify"))) {
            return match(FURNACE_INDICES, args[3]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("admin")
                && hasPermission(sender, "kafurnace.admin.furnace.open")) {
            return match(List.of("open"), args[3]);
        }
        if (args.length == 5 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("furnace")) {
            List<String> operations = new ArrayList<>();
            if (hasPermission(sender, "kafurnace.admin.furnace.view")) {
                operations.add("get");
            }
            if (hasPermission(sender, "kafurnace.admin.furnace.modify")) {
                operations.add("set");
                operations.add("reset");
            }
            return match(operations, args[4]);
        }
        if (args.length == 6 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("furnace")
                && (args[4].equalsIgnoreCase("set") || args[4].equalsIgnoreCase("reset"))
                && hasPermission(sender, "kafurnace.admin.furnace.modify")) {
            List<String> properties = new ArrayList<>();
            for (FurnaceUpgradeType type : FurnaceUpgradeType.values()) properties.add(type.configKey());
            for (FurnaceUnlockType type : FurnaceUnlockType.values()) properties.add(type.configKey());
            return match(properties, args[5]);
        }
        if (args.length == 7 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("furnace")
                && args[4].equalsIgnoreCase("set")
                && hasPermission(sender, "kafurnace.admin.furnace.modify")) {
            return FurnaceUnlockType.parse(args[5]) == null
                    ? match(List.of("1", "2", "3", "4", "5", "6"), args[6])
                    : match(List.of("true", "false"), args[6]);
        }
        return List.of();
    }

    /** 按不区分大小写的前缀过滤补全候选。 */
    private List<String> match(List<String> values, String prefix) {
        return values.stream().filter(value -> value.regionMatches(true, 0, prefix, 0, prefix.length())).toList();
    }
}
