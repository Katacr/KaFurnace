package org.katacr.kafurnace.config;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeEffects;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.PaymentPrice;
import org.katacr.kafurnace.upgrade.PaymentProvider;
import org.katacr.kafurnace.upgrade.UpgradeSettings;
import org.katacr.kafurnace.upgrade.UpgradeSettings.UpgradeLevel;

/** 释放、补齐、严格校验并原子发布 upgrades.yml 配置快照。 */
public final class UpgradeConfigService implements FurnaceUpgradeEffects {
    private static final String RESOURCE_NAME = "upgrades.yml";
    private static final int CURRENT_VERSION = 2;

    private final JavaPlugin plugin;
    private final MessageService messages;
    private volatile UpgradeSettings current;

    /** 创建绑定插件数据目录和本地化日志的升级配置服务。 */
    public UpgradeConfigService(JavaPlugin plugin, MessageService messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    /** 首次释放配置，补齐后加载；无效配置会阻止插件带歧义启动。 */
    public synchronized UpgradeSettings initialize() {
        File file = new File(plugin.getDataFolder(), RESOURCE_NAME);
        if (!file.isFile()) {
            plugin.saveResource(RESOURCE_NAME, false);
        }
        UpgradeSettings loaded = loadAndUpdate(file);
        current = loaded;
        return loaded;
    }

    /** 重新读取并先完成校验，只有全部成功才替换当前运行配置。 */
    public synchronized UpgradeSettings reload() {
        UpgradeSettings loaded = loadAndUpdate(new File(plugin.getDataFolder(), RESOURCE_NAME));
        current = loaded;
        return loaded;
    }

    /** 返回最近一次成功发布的升级配置快照。 */
    public UpgradeSettings current() {
        UpgradeSettings settings = current;
        if (settings == null) {
            throw new IllegalStateException("升级配置尚未初始化");
        }
        return settings;
    }

    /** 为之后点燃的燃料提供当前热重载倍率。 */
    @Override
    public double fuelDurationMultiplier(int level) {
        return current().fuelDurationMultiplier(level);
    }

    /** 为之后开始的熔炼轮次提供当前热重载倍率。 */
    @Override
    public double smeltingSpeedMultiplier(int level) {
        return current().smeltingSpeedMultiplier(level);
    }

    /** 合并 JAR 内缺失键、保存配置版本并执行完整语义校验。 */
    private UpgradeSettings loadAndUpdate(File file) {
        try (InputStream stream = plugin.getResource(RESOURCE_NAME)) {
            if (stream == null) {
                throw new IllegalStateException("JAR 内缺少 " + RESOURCE_NAME);
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
            YamlConfiguration user = YamlConfiguration.loadConfiguration(file);
            int added = mergeMissingValues(defaults, user);
            if (user.getInt("config-version", 0) < CURRENT_VERSION) {
                user.set("config-version", CURRENT_VERSION);
                added++;
            }
            UpgradeSettings parsed = parse(user);
            if (added > 0) {
                user.save(file);
                plugin.getLogger().info(messages.get(
                        "plugin.upgrades-config-updated", "count", Integer.toString(added)
                ));
            }
            return parsed;
        } catch (Exception exception) {
            throw new IllegalStateException("无法加载 " + RESOURCE_NAME + ": " + exception.getMessage(), exception);
        }
    }

    /** 只复制用户文件中完全缺失的叶子键并返回新增数量。 */
    static int mergeMissingValues(YamlConfiguration defaults, YamlConfiguration user) {
        int added = 0;
        for (String key : defaults.getKeys(true)) {
            if (!defaults.isConfigurationSection(key) && !user.contains(key)) {
                user.set(key, defaults.get(key));
                added++;
            }
        }
        return added;
    }

    /** 把升级 YAML 解析为完整不可变配置，缺失任一发布键都会失败。 */
    static UpgradeSettings parse(YamlConfiguration config) {
        Map<Integer, PaymentPrice> furnacePrices = new LinkedHashMap<>();
        for (int index = 1; index <= 10; index++) {
            furnacePrices.put(index, readPrice(config, "furnace_purchase.prices." + index));
        }

        EnumMap<FurnaceType, PaymentPrice> typePrices = new EnumMap<>(FurnaceType.class);
        for (FurnaceType type : FurnaceType.values()) {
            typePrices.put(type, readPrice(config, "type_switch." + configKey(type)));
        }

        EnumMap<FurnaceUnlockType, PaymentPrice> unlockPrices = new EnumMap<>(FurnaceUnlockType.class);
        for (FurnaceUnlockType type : FurnaceUnlockType.values()) {
            unlockPrices.put(type, readPrice(config, "unlocks." + type.configKey()));
        }

        EnumMap<FurnaceUpgradeType, Map<Integer, UpgradeLevel>> levels =
                new EnumMap<>(FurnaceUpgradeType.class);
        for (FurnaceUpgradeType type : FurnaceUpgradeType.values()) {
            Map<Integer, UpgradeLevel> configuredLevels = new LinkedHashMap<>();
            double previousMultiplier = 1.0D;
            for (int level = 2; level <= UpgradeSettings.MAX_LEVEL; level++) {
                String path = "upgrades." + type.configKey() + ".levels." + level;
                PaymentPrice price = readPrice(config, path);
                double multiplier = switch (type) {
                    case FUEL_EFFICIENCY -> requiredDouble(config, path + ".burn_duration_multiplier");
                    case SMELTING_SPEED -> requiredDouble(config, path + ".speed_multiplier");
                    default -> 1.0D;
                };
                if (multiplier < previousMultiplier) {
                    throw new IllegalArgumentException(path + " 的倍率不能低于前一级");
                }
                configuredLevels.put(level, new UpgradeLevel(price, multiplier));
                previousMultiplier = multiplier;
            }
            levels.put(type, configuredLevels);
        }
        return new UpgradeSettings(furnacePrices, typePrices, unlockPrices, levels);
    }

    /** 读取一个 provider/price 配置节。 */
    private static PaymentPrice readPrice(YamlConfiguration config, String path) {
        ConfigurationSection section = config.getConfigurationSection(path);
        if (section == null) {
            throw new IllegalArgumentException("缺少配置节: " + path);
        }
        PaymentProvider provider = PaymentProvider.parse(section.getString("provider"), path);
        if (!(section.get("price") instanceof Number)) {
            throw new IllegalArgumentException(path + ".price 必须是数字");
        }
        double amount = section.getDouble("price");
        if (provider == PaymentProvider.PLAYERPOINTS && amount > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(path + ".price 超出 PlayerPoints 整数范围");
        }
        return new PaymentPrice(provider, amount);
    }

    /** 读取一个必需的有限正小数。 */
    private static double requiredDouble(YamlConfiguration config, String path) {
        if (!(config.get(path) instanceof Number)) {
            throw new IllegalArgumentException(path + " 必须是数字");
        }
        double value = config.getDouble(path);
        if (!Double.isFinite(value) || value <= 0.0D) {
            throw new IllegalArgumentException(path + " 必须是有限正数");
        }
        return value;
    }

    /** 映射领域枚举与 upgrades.yml 中的设备类型键。 */
    private static String configKey(FurnaceType type) {
        return type.name().toLowerCase(java.util.Locale.ROOT);
    }
}
