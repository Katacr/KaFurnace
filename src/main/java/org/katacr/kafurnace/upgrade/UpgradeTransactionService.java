package org.katacr.kafurnace.upgrade;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.katacr.kafurnace.config.UpgradeConfigService;
import org.katacr.kafurnace.economy.PaymentService;
import org.katacr.kafurnace.economy.PaymentService.ChargeResult;
import org.katacr.kafurnace.economy.PaymentService.ChargeStatus;
import org.katacr.kafurnace.economy.PaymentService.Receipt;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.permission.FurnacePermissionService;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.service.FurnaceService.FurnaceTypeChange;
import org.katacr.kafurnace.service.FurnaceService.UpgradeUpdate;

/** 协调价格校验、扣款、关键数据库提交和失败退款的升级业务事务。 */
public final class UpgradeTransactionService {
    private final FurnaceService furnaces;
    private final Supplier<UpgradeSettings> settings;
    private final PaymentService payments;
    private final Logger logger;
    private final FurnacePermissionService permissions;

    /** 创建连接领域服务、热重载价格与经济适配器的事务服务。 */
    public UpgradeTransactionService(
            FurnaceService furnaces,
            UpgradeConfigService configs,
            PaymentService payments,
            Logger logger
    ) {
        this(furnaces, configs::current, payments, logger);
    }

    /** 创建使用可控配置快照提供器的事务服务，供领域测试隔离文件系统。 */
    public UpgradeTransactionService(
            FurnaceService furnaces,
            Supplier<UpgradeSettings> settings,
            PaymentService payments,
            Logger logger
    ) {
        this(furnaces, settings, payments, logger, new FurnacePermissionService());
    }

    /** 创建允许注入权限策略的事务服务，供权限边界测试和生产复用。 */
    public UpgradeTransactionService(
            FurnaceService furnaces,
            Supplier<UpgradeSettings> settings,
            PaymentService payments,
            Logger logger,
            FurnacePermissionService permissions
    ) {
        this.furnaces = Objects.requireNonNull(furnaces, "furnaces");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.payments = Objects.requireNonNull(payments, "payments");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    /** 扣款并创建玩家下一座普通熔炉；第一座仍由主菜单免费创建。 */
    public Result purchaseFurnace(Player player, long now) {
        UUID ownerId = player.getUniqueId();
        synchronized (payments.lock(ownerId)) {
            Optional<Integer> next = furnaces.nextPurchasableIndex(ownerId);
            int maximum = permissions.maxFurnaces(player);
            if (next.isEmpty()
                    || next.get() > maximum
                    || furnaces.list(ownerId).size() >= maximum) {
                return Result.of(Status.MAX_FURNACES);
            }
            PaymentPrice price = settings.get().furnacePrice(next.get());
            return paid(player, price, "purchase furnace #" + next.get(), () -> {
                Optional<FurnaceSnapshot> purchased = furnaces.purchase(ownerId, now);
                return purchased.map(Result::success).orElseGet(() -> Result.of(Status.MAX_FURNACES));
            });
        }
    }

    /** 按目标类型价格扣款，并仅在熔炉完全空置时切换类型。 */
    public Result switchType(Player player, UUID furnaceId, FurnaceType target, long now) {
        UUID ownerId = player.getUniqueId();
        synchronized (payments.lock(ownerId)) {
            FurnaceSnapshot snapshot = furnaces.snapshot(ownerId, furnaceId).orElse(null);
            if (snapshot == null) {
                return Result.of(Status.NOT_FOUND);
            }
            if (snapshot.type() == target) {
                return Result.of(Status.SAME_TYPE);
            }
            if (!permissions.canSwitchType(player, target)) {
                return Result.of(Status.NO_PERMISSION);
            }
            if (!completelyEmpty(snapshot)) {
                return Result.of(Status.FURNACE_NOT_EMPTY);
            }
            PaymentPrice price = settings.get().typePrice(target);
            return paid(player, price, "switch type to " + target, () -> mapTypeChange(
                    furnaces.changeType(ownerId, furnaceId, target, now), ownerId, furnaceId
            ));
        }
    }

    /** 只允许从当前等级逐级购买到下一级，并按目标等级配置收费。 */
    public Result upgrade(
            Player player,
            UUID furnaceId,
            FurnaceUpgradeType type,
            long now
    ) {
        UUID ownerId = player.getUniqueId();
        synchronized (payments.lock(ownerId)) {
            FurnaceSnapshot snapshot = furnaces.snapshot(ownerId, furnaceId).orElse(null);
            if (snapshot == null) {
                return Result.of(Status.NOT_FOUND);
            }
            int current = snapshot.upgrades().level(type);
            int maximum = permissions.maxUpgradeLevel(player, type);
            if (current >= maximum) {
                return Result.of(Status.MAX_LEVEL);
            }
            int target = current + 1;
            PaymentPrice price = settings.get().upgradeLevel(type, target).price();
            return paid(player, price, "upgrade " + type + " to " + target, () -> {
                FurnaceUpgradeState updated = snapshot.upgrades().withLevel(type, target);
                UpgradeUpdate result = furnaces.changeUpgrades(ownerId, furnaceId, updated, now);
                return mapUpgradeUpdate(result, ownerId, furnaceId);
            });
        }
    }

    /** 只允许为一座熔炉购买一次指定永久能力。 */
    public Result unlock(
            Player player,
            UUID furnaceId,
            FurnaceUnlockType type,
            long now
    ) {
        UUID ownerId = player.getUniqueId();
        synchronized (payments.lock(ownerId)) {
            FurnaceSnapshot snapshot = furnaces.snapshot(ownerId, furnaceId).orElse(null);
            if (snapshot == null) {
                return Result.of(Status.NOT_FOUND);
            }
            if (snapshot.upgrades().unlocked(type)) {
                return Result.of(Status.ALREADY_UNLOCKED);
            }
            if (!permissions.canUnlock(player, type)) {
                return Result.of(Status.NO_PERMISSION);
            }
            PaymentPrice price = settings.get().unlockPrice(type);
            return paid(player, price, "unlock " + type, () -> mapUpgradeUpdate(
                    furnaces.changeUpgrades(
                            ownerId,
                            furnaceId,
                            snapshot.upgrades().withUnlock(type, true),
                            now
                    ),
                    ownerId,
                    furnaceId
            ));
        }
    }

    /** 管理员跳过经济，强制设置一个等级但仍执行范围、槽位和数据库校验。 */
    public Result adminSetLevel(
            UUID ownerId,
            int furnaceIndex,
            FurnaceUpgradeType type,
            int level,
            long now
    ) {
        synchronized (payments.lock(ownerId)) {
            if (level < UpgradeSettings.MIN_LEVEL || level > UpgradeSettings.MAX_LEVEL) {
                return Result.of(Status.INVALID_VALUE);
            }
            FurnaceSnapshot snapshot = furnaces.snapshotByIndex(ownerId, furnaceIndex).orElse(null);
            if (snapshot == null) {
                return Result.of(Status.NOT_FOUND);
            }
            try {
                return mapUpgradeUpdate(
                        furnaces.changeUpgrades(
                                ownerId, snapshot.furnaceId(), snapshot.upgrades().withLevel(type, level), now
                        ),
                        ownerId,
                        snapshot.furnaceId()
                );
            } catch (RuntimeException exception) {
                logger.log(Level.WARNING, "管理员升级写入失败 player=" + ownerId, exception);
                return Result.of(Status.PERSISTENCE_FAILED);
            }
        }
    }

    /** 管理员跳过经济，强制设置一个永久能力开关并立即持久化。 */
    public Result adminSetUnlock(
            UUID ownerId,
            int furnaceIndex,
            FurnaceUnlockType type,
            boolean enabled,
            long now
    ) {
        synchronized (payments.lock(ownerId)) {
            FurnaceSnapshot snapshot = furnaces.snapshotByIndex(ownerId, furnaceIndex).orElse(null);
            if (snapshot == null) {
                return Result.of(Status.NOT_FOUND);
            }
            try {
                return mapUpgradeUpdate(
                        furnaces.changeUpgrades(
                                ownerId, snapshot.furnaceId(), snapshot.upgrades().withUnlock(type, enabled), now
                        ),
                        ownerId,
                        snapshot.furnaceId()
                );
            } catch (RuntimeException exception) {
                logger.log(Level.WARNING, "管理员解锁写入失败 player=" + ownerId, exception);
                return Result.of(Status.PERSISTENCE_FAILED);
            }
        }
    }

    /** 返回玩家指定序号熔炉的当前管理快照。 */
    public Optional<FurnaceSnapshot> inspect(UUID ownerId, int furnaceIndex) {
        return furnaces.snapshotByIndex(ownerId, furnaceIndex);
    }

    /** 返回当前提供者是否可用，供菜单变量显示不可购买状态。 */
    public boolean providerAvailable(PaymentProvider provider) {
        return payments.available(provider);
    }

    /** 执行扣款和领域提交；任何非成功结果或异常都会触发补偿退款。 */
    private Result paid(
            OfflinePlayer player,
            PaymentPrice price,
            String reason,
            Supplier<Result> mutation
    ) {
        ChargeResult charge = payments.charge(player, price);
        if (charge.status() != ChargeStatus.SUCCESS) {
            return Result.of(mapCharge(charge.status()), price);
        }
        Receipt receipt = charge.receipt();
        try {
            Result result = mutation.get().withPrice(price);
            if (result.status() != Status.SUCCESS) {
                receipt.refund(reason + ": " + result.status());
            }
            return result;
        } catch (RuntimeException exception) {
            receipt.refund(reason + ": database mutation failed");
            logger.log(Level.WARNING, "KaFurnace 已取消并补偿升级事务 player="
                    + player.getUniqueId() + " reason=" + reason, exception);
            return Result.of(Status.PERSISTENCE_FAILED, price);
        }
    }

    /** 将支付层状态映射为玩家可理解的业务结果。 */
    private Status mapCharge(ChargeStatus status) {
        return switch (status) {
            case PROVIDER_UNAVAILABLE -> Status.PROVIDER_UNAVAILABLE;
            case INSUFFICIENT_FUNDS -> Status.INSUFFICIENT_FUNDS;
            case WITHDRAW_FAILED -> Status.PAYMENT_FAILED;
            case SUCCESS -> throw new IllegalArgumentException("successful charge cannot be mapped as failure");
        };
    }

    /** 将类型切换结果映射为统一事务结果。 */
    private Result mapTypeChange(FurnaceTypeChange result, UUID ownerId, UUID furnaceId) {
        return switch (result) {
            case SUCCESS -> furnaces.snapshot(ownerId, furnaceId).map(Result::success)
                    .orElseGet(() -> Result.of(Status.NOT_FOUND));
            case NOT_FOUND -> Result.of(Status.NOT_FOUND);
            case NOT_EMPTY -> Result.of(Status.FURNACE_NOT_EMPTY);
            case SAME_TYPE -> Result.of(Status.SAME_TYPE);
        };
    }

    /** 将升级写入结果映射为统一事务结果。 */
    private Result mapUpgradeUpdate(UpgradeUpdate result, UUID ownerId, UUID furnaceId) {
        return switch (result) {
            case SUCCESS -> furnaces.snapshot(ownerId, furnaceId).map(Result::success)
                    .orElseGet(() -> Result.of(Status.NOT_FOUND));
            case NOT_FOUND -> Result.of(Status.NOT_FOUND);
            case LOCKED_SLOT_NOT_EMPTY -> Result.of(Status.LOCKED_SLOT_NOT_EMPTY);
        };
    }

    /** 判断三个多槽库存、遗留在制品和已点燃燃料是否全部为空。 */
    private boolean completelyEmpty(FurnaceSnapshot snapshot) {
        return allEmpty(snapshot.inputs())
                && allEmpty(snapshot.fuels())
                && allEmpty(snapshot.outputs())
                && snapshot.burnRemainingMillis() <= 0L;
    }

    /** 判断一组逻辑槽位是否全部为空。 */
    private boolean allEmpty(List<ItemStack> items) {
        return items.stream().allMatch(this::empty);
    }

    /** 判断 Bukkit 物品是否为空引用、空气或零数量。 */
    private boolean empty(ItemStack item) {
        return item == null || item.getType().isAir() || item.getAmount() <= 0;
    }

    /** 表示一次购买、升级或管理写入的完整结果。 */
    public record Result(Status status, FurnaceSnapshot snapshot, PaymentPrice price) {
        /** 保持状态非空。 */
        public Result {
            Objects.requireNonNull(status, "status");
        }

        /** 创建不带快照和价格的业务结果。 */
        public static Result of(Status status) {
            return new Result(status, null, null);
        }

        /** 创建只携带收费价格的业务结果。 */
        public static Result of(Status status, PaymentPrice price) {
            return new Result(status, null, price);
        }

        /** 创建成功并携带最新权威快照的结果。 */
        public static Result success(FurnaceSnapshot snapshot) {
            return new Result(Status.SUCCESS, snapshot, null);
        }

        /** 返回补充价格后的新结果。 */
        private Result withPrice(PaymentPrice price) {
            return new Result(status, snapshot, price);
        }
    }

    /** 区分事务所有可恢复的玩家和管理员业务状态。 */
    public enum Status {
        SUCCESS,
        NOT_FOUND,
        MAX_FURNACES,
        SAME_TYPE,
        FURNACE_NOT_EMPTY,
        MAX_LEVEL,
        ALREADY_UNLOCKED,
        NO_PERMISSION,
        INVALID_VALUE,
        LOCKED_SLOT_NOT_EMPTY,
        PROVIDER_UNAVAILABLE,
        INSUFFICIENT_FUNDS,
        PAYMENT_FAILED,
        PERSISTENCE_FAILED
    }
}
