package org.katacr.kafurnace.economy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.katacr.kafurnace.upgrade.PaymentPrice;
import org.katacr.kafurnace.upgrade.PaymentProvider;

/** 串行化单玩家扣款并为后续数据库失败提供可审计的补偿退款。 */
public final class PaymentService {
    private final Map<PaymentProvider, PaymentGateway> gateways;
    private final Object[] playerLocks = new Object[64];
    private final Logger logger;

    /** 创建使用 Vault 与 PlayerPoints 运行时适配器的支付服务。 */
    public PaymentService(Logger logger) {
        this(List.of(new VaultPaymentGateway(), new PlayerPointsPaymentGateway()), logger);
    }

    /** 创建使用指定适配器的支付服务，供事务测试注入可控经济后端。 */
    public PaymentService(List<PaymentGateway> gateways, Logger logger) {
        EnumMap<PaymentProvider, PaymentGateway> indexed = new EnumMap<>(PaymentProvider.class);
        for (PaymentGateway gateway : gateways) {
            if (indexed.put(gateway.provider(), gateway) != null) {
                throw new IllegalArgumentException("duplicate payment gateway: " + gateway.provider());
            }
        }
        this.gateways = Map.copyOf(indexed);
        this.logger = Objects.requireNonNull(logger, "logger");
        java.util.Arrays.setAll(playerLocks, ignored -> new Object());
    }

    /** 返回指定经济提供者当前是否可用。 */
    public boolean available(PaymentProvider provider) {
        PaymentGateway gateway = gateways.get(provider);
        return gateway != null && gateway.available();
    }

    /** 在单玩家锁内检查余额并扣款，返回可用于补偿的收据。 */
    public ChargeResult charge(OfflinePlayer player, PaymentPrice price) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(price, "price");
        synchronized (lock(player.getUniqueId())) {
            PaymentGateway gateway = gateways.get(price.provider());
            if (gateway == null || !gateway.available()) {
                return new ChargeResult(ChargeStatus.PROVIDER_UNAVAILABLE, null);
            }
            try {
                if (gateway.balance(player) < price.amount()) {
                    return new ChargeResult(ChargeStatus.INSUFFICIENT_FUNDS, null);
                }
                if (!gateway.withdraw(player, price.amount())) {
                    return new ChargeResult(ChargeStatus.WITHDRAW_FAILED, null);
                }
                return new ChargeResult(
                        ChargeStatus.SUCCESS,
                        new Receipt(player, price, gateway, lock(player.getUniqueId()), logger)
                );
            } catch (Exception exception) {
                logger.log(Level.WARNING, "KaFurnace 经济扣款失败 provider=" + price.provider()
                        + " player=" + player.getUniqueId(), exception);
                return new ChargeResult(ChargeStatus.WITHDRAW_FAILED, null);
            }
        }
    }

    /** 返回每个玩家稳定的事务锁，供升级服务覆盖校验、扣款与数据库提交。 */
    public Object lock(UUID playerId) {
        return playerLocks[(playerId.hashCode() & Integer.MAX_VALUE) % playerLocks.length];
    }

    /** 表示一次扣款尝试的业务状态和可选成功收据。 */
    public record ChargeResult(ChargeStatus status, Receipt receipt) {
        /** 保持状态非空，并要求成功结果一定携带收据。 */
        public ChargeResult {
            Objects.requireNonNull(status, "status");
            if ((status == ChargeStatus.SUCCESS) != (receipt != null)) {
                throw new IllegalArgumentException("successful charge must contain a receipt");
            }
        }
    }

    /** 区分经济不可用、余额不足、扣款错误和成功。 */
    public enum ChargeStatus {
        SUCCESS,
        PROVIDER_UNAVAILABLE,
        INSUFFICIENT_FUNDS,
        WITHDRAW_FAILED
    }

    /** 保存成功扣款信息，并确保同一收据最多执行一次退款。 */
    public static final class Receipt {
        private final OfflinePlayer player;
        private final PaymentPrice price;
        private final PaymentGateway gateway;
        private final Object playerLock;
        private final Logger logger;
        private boolean refunded;

        /** 创建只由 PaymentService 成功扣款路径产生的收据。 */
        private Receipt(
                OfflinePlayer player,
                PaymentPrice price,
                PaymentGateway gateway,
                Object playerLock,
                Logger logger
        ) {
            this.player = player;
            this.price = price;
            this.gateway = gateway;
            this.playerLock = playerLock;
            this.logger = logger;
        }

        /** 在原玩家经济锁内执行一次补偿退款；失败时写入 SEVERE 审计日志。 */
        public boolean refund(String reason) {
            synchronized (playerLock) {
                if (refunded) {
                    return true;
                }
                try {
                    refunded = gateway.refund(player, price.amount());
                } catch (Exception exception) {
                    logger.log(Level.SEVERE, auditMessage(reason), exception);
                    return false;
                }
                if (!refunded) {
                    logger.severe(auditMessage(reason));
                }
                return refunded;
            }
        }

        /** 返回退款失败时必须保留的玩家、提供者、金额和原因。 */
        private String auditMessage(String reason) {
            return "KaFurnace 补偿退款失败 player=" + player.getUniqueId()
                    + " provider=" + price.provider() + " amount=" + price.displayAmount()
                    + " reason=" + reason;
        }
    }
}
