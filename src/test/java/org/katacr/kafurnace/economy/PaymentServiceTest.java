package org.katacr.kafurnace.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.upgrade.PaymentPrice;
import org.katacr.kafurnace.upgrade.PaymentProvider;

/** 验证可选经济提供者的余额、扣款和单次补偿收据。 */
class PaymentServiceTest {
    /** 成功扣款后同一收据只退款一次。 */
    @Test
    void successfulReceiptRefundsAtMostOnce() {
        FakeGateway gateway = new FakeGateway(true, 100.0D);
        PaymentService service = new PaymentService(List.of(gateway), Logger.getAnonymousLogger());

        PaymentService.ChargeResult result = service.charge(
                player(UUID.randomUUID()), new PaymentPrice(PaymentProvider.VAULT, 25.0D)
        );

        assertEquals(PaymentService.ChargeStatus.SUCCESS, result.status());
        assertEquals(75.0D, gateway.balance);
        assertTrue(result.receipt().refund("test"));
        assertTrue(result.receipt().refund("duplicate"));
        assertEquals(100.0D, gateway.balance);
        assertEquals(1, gateway.refunds);
    }

    /** 提供者缺失和余额不足都不得调用扣款。 */
    @Test
    void rejectsUnavailableProviderAndInsufficientBalance() {
        FakeGateway gateway = new FakeGateway(false, 5.0D);
        PaymentService service = new PaymentService(List.of(gateway), Logger.getAnonymousLogger());
        OfflinePlayer player = player(UUID.randomUUID());

        assertEquals(
                PaymentService.ChargeStatus.PROVIDER_UNAVAILABLE,
                service.charge(player, new PaymentPrice(PaymentProvider.VAULT, 1.0D)).status()
        );
        gateway.available = true;
        assertEquals(
                PaymentService.ChargeStatus.INSUFFICIENT_FUNDS,
                service.charge(player, new PaymentPrice(PaymentProvider.VAULT, 10.0D)).status()
        );
        assertFalse(gateway.withdrawn);
    }

    /** 创建只提供稳定 UUID 的离线玩家替身。 */
    private OfflinePlayer player(UUID playerId) {
        return (OfflinePlayer) Proxy.newProxyInstance(
                OfflinePlayer.class.getClassLoader(),
                new Class<?>[]{OfflinePlayer.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getUniqueId" -> playerId;
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> null;
                }
        );
    }

    /** 提供可控余额和调用计数的测试经济后端。 */
    private static final class FakeGateway implements PaymentGateway {
        private boolean available;
        private double balance;
        private boolean withdrawn;
        private int refunds;

        /** 创建指定可用状态和初始余额的后端。 */
        private FakeGateway(boolean available, double balance) {
            this.available = available;
            this.balance = balance;
        }

        /** 测试后端模拟 Vault。 */
        @Override
        public PaymentProvider provider() {
            return PaymentProvider.VAULT;
        }

        /** 返回当前可控状态。 */
        @Override
        public boolean available() {
            return available;
        }

        /** 返回当前测试余额。 */
        @Override
        public double balance(OfflinePlayer player) {
            return balance;
        }

        /** 余额充足时扣款。 */
        @Override
        public boolean withdraw(OfflinePlayer player, double amount) {
            withdrawn = true;
            if (balance < amount) return false;
            balance -= amount;
            return true;
        }

        /** 记录并执行补偿退款。 */
        @Override
        public boolean refund(OfflinePlayer player, double amount) {
            refunds++;
            balance += amount;
            return true;
        }
    }
}
