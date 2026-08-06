package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.upgrade.FurnaceUnlockType;
import org.katacr.kafurnace.upgrade.FurnaceUpgradeType;
import org.katacr.kafurnace.upgrade.PaymentProvider;
import org.katacr.kafurnace.upgrade.UpgradeSettings;

/** 验证 upgrades.yml 的完整价格矩阵和严格数值边界。 */
class UpgradeConfigServiceTest {
    /** 验证发布配置能够解析购买、切换、解锁和五类目标等级。 */
    @Test
    void parsesBundledUpgradeMatrix() {
        UpgradeSettings settings = UpgradeConfigService.parse(loadBundled());

        assertEquals(PaymentProvider.VAULT, settings.furnacePrice(1).provider());
        assertEquals(500.0D, settings.furnacePrice(1).amount());
        assertEquals(PaymentProvider.VAULT, settings.furnacePrice(2).provider());
        assertEquals(5000, settings.furnacePrice(10).pointsAmount());
        assertEquals(1500.0D, settings.typePrice(FurnaceType.BLAST_FURNACE).amount());
        assertEquals(500, settings.unlockPrice(FurnaceUnlockType.OFFLINE_SMELTING).pointsAmount());
        assertEquals(
                2.0D,
                settings.upgradeLevel(FurnaceUpgradeType.SMELTING_SPEED, 6).effectMultiplier()
        );
        assertEquals(1.0D, settings.fuelDurationMultiplier(1));
    }

    /** PlayerPoints 小数价格必须拒绝，不能在运行时静默截断。 */
    @Test
    void rejectsFractionalPlayerPointsPrice() {
        YamlConfiguration config = loadBundled();
        config.set("unlocks.offline_smelting.price", 1.5D);

        assertThrows(IllegalArgumentException.class, () -> UpgradeConfigService.parse(config));
    }

    /** 倍率倒退必须拒绝，避免更高等级反而降低已购买效果。 */
    @Test
    void rejectsDecreasingMultiplier() {
        YamlConfiguration config = loadBundled();
        config.set("upgrades.fuel_efficiency.levels.4.burn_duration_multiplier", 1.1D);

        assertThrows(IllegalArgumentException.class, () -> UpgradeConfigService.parse(config));
    }

    /** 验证 1.0.0 的升级配置会补入一级价格，同时保留管理员已有的二级价格。 */
    @Test
    void addsMissingFirstFurnacePriceWithoutOverwritingExistingPrices() {
        YamlConfiguration defaults = loadBundled();
        YamlConfiguration user = loadBundled();
        user.set("config-version", 1);
        user.set("furnace_purchase.prices.1", null);
        user.set("furnace_purchase.prices.2.price", 2345.0D);

        int added = UpgradeConfigService.mergeMissingValues(defaults, user);

        assertEquals(2, added);
        assertEquals("vault", user.getString("furnace_purchase.prices.1.provider"));
        assertEquals(500.0D, user.getDouble("furnace_purchase.prices.1.price"));
        assertEquals(2345.0D, user.getDouble("furnace_purchase.prices.2.price"));
    }

    /** 从测试 classpath 读取发布升级配置。 */
    private YamlConfiguration loadBundled() {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("upgrades.yml")) {
            if (stream == null) {
                throw new IllegalStateException("测试资源中缺少 upgrades.yml");
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取 upgrades.yml", exception);
        }
    }
}
