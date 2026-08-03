package org.katacr.kafurnace.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.economy.PaymentGateway;
import org.katacr.kafurnace.economy.PaymentService;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.storage.FurnacePersistenceException;
import org.katacr.kafurnace.storage.FurnaceRepository;
import org.katacr.kafurnace.upgrade.UpgradeSettings.UpgradeLevel;

/** 验证扣款、数据库提交和补偿退款组成同一个升级业务事务。 */
class UpgradeTransactionServiceTest {
    /** 关键保存失败时领域状态恢复且经济余额完整退回。 */
    @Test
    void refundsAndRestoresStateWhenCriticalSaveFails() {
        FailingRepository repository = new FailingRepository();
        FurnaceService furnaces = service(repository);
        UUID ownerId = UUID.randomUUID();
        UUID furnaceId = furnaces.getOrCreate(ownerId, 0L).furnaceId();
        FakeGateway gateway = new FakeGateway(100.0D);
        UpgradeTransactionService transactions = transactions(furnaces, gateway);
        repository.failNextCritical.set(true);

        UpgradeTransactionService.Result result = transactions.upgrade(
                player(ownerId), furnaceId, FurnaceUpgradeType.INPUT_SLOT, 1L
        );

        assertEquals(UpgradeTransactionService.Status.PERSISTENCE_FAILED, result.status());
        assertEquals(100.0D, gateway.balance);
        assertEquals(1, gateway.refunds);
        assertEquals(1, furnaces.snapshot(ownerId, furnaceId).orElseThrow().upgrades().inputSlotLevel());
        furnaces.close();
    }

    /** 成功永久解锁只扣款一次，重复购买不会再次调用经济后端。 */
    @Test
    void permanentUnlockCannotBePurchasedTwice() {
        FailingRepository repository = new FailingRepository();
        FurnaceService furnaces = service(repository);
        UUID ownerId = UUID.randomUUID();
        UUID furnaceId = furnaces.getOrCreate(ownerId, 0L).furnaceId();
        FakeGateway gateway = new FakeGateway(100.0D);
        UpgradeTransactionService transactions = transactions(furnaces, gateway);
        OfflinePlayer player = player(ownerId);

        assertEquals(
                UpgradeTransactionService.Status.SUCCESS,
                transactions.unlock(player, furnaceId, FurnaceUnlockType.OFFLINE_SMELTING, 1L).status()
        );
        assertEquals(
                UpgradeTransactionService.Status.ALREADY_UNLOCKED,
                transactions.unlock(player, furnaceId, FurnaceUnlockType.OFFLINE_SMELTING, 2L).status()
        );

        assertEquals(90.0D, gateway.balance);
        assertEquals(1, gateway.withdrawals);
        assertTrue(furnaces.snapshot(ownerId, furnaceId).orElseThrow().upgrades().offlineSmeltingEnabled());
        furnaces.close();
    }

    /** 创建使用无配方内存引擎的领域服务。 */
    private FurnaceService service(FurnaceRepository repository) {
        return new FurnaceService(
                new FurnaceEngine((type, input) -> Optional.empty(), fuel -> Optional.empty(), 64),
                repository,
                0L,
                10
        );
    }

    /** 创建全部测试项目统一使用十元 Vault 价格的事务服务。 */
    private UpgradeTransactionService transactions(FurnaceService furnaces, FakeGateway gateway) {
        PaymentService payments = new PaymentService(List.of(gateway), Logger.getAnonymousLogger());
        return new UpgradeTransactionService(
                furnaces,
                this::settings,
                payments,
                Logger.getAnonymousLogger()
        );
    }

    /** 构建覆盖全部发布键的最小不可变升级配置。 */
    private UpgradeSettings settings() {
        PaymentPrice price = new PaymentPrice(PaymentProvider.VAULT, 10.0D);
        Map<Integer, PaymentPrice> furnaces = new LinkedHashMap<>();
        for (int index = 2; index <= 10; index++) furnaces.put(index, price);
        EnumMap<FurnaceType, PaymentPrice> types = new EnumMap<>(FurnaceType.class);
        for (FurnaceType type : FurnaceType.values()) types.put(type, price);
        EnumMap<FurnaceUnlockType, PaymentPrice> unlocks = new EnumMap<>(FurnaceUnlockType.class);
        for (FurnaceUnlockType type : FurnaceUnlockType.values()) unlocks.put(type, price);
        EnumMap<FurnaceUpgradeType, Map<Integer, UpgradeLevel>> levels =
                new EnumMap<>(FurnaceUpgradeType.class);
        for (FurnaceUpgradeType type : FurnaceUpgradeType.values()) {
            Map<Integer, UpgradeLevel> targetLevels = new LinkedHashMap<>();
            for (int level = 2; level <= 6; level++) {
                targetLevels.put(level, new UpgradeLevel(price, 1.0D + (level - 1) * 0.2D));
            }
            levels.put(type, targetLevels);
        }
        return new UpgradeSettings(furnaces, types, unlocks, levels);
    }

    /** 创建只暴露 UUID 的离线玩家替身。 */
    private OfflinePlayer player(UUID ownerId) {
        return (OfflinePlayer) Proxy.newProxyInstance(
                OfflinePlayer.class.getClassLoader(),
                new Class<?>[]{OfflinePlayer.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getUniqueId" -> ownerId;
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> null;
                }
        );
    }

    /** 提供可失败关键写入的内存仓库。 */
    private static final class FailingRepository implements FurnaceRepository {
        private final AtomicBoolean failNextCritical = new AtomicBoolean();

        /** 测试从空仓库启动。 */
        @Override
        public List<FurnaceData> loadAll() {
            return List.of();
        }

        /** 普通快照无需记录。 */
        @Override
        public void save(FurnaceData data) {
        }

        /** 按测试开关拒绝下一次关键快照。 */
        @Override
        public void saveCritical(FurnaceData data) {
            if (failNextCritical.compareAndSet(true, false)) {
                throw new FurnacePersistenceException("test failure", new IllegalStateException("offline"));
            }
        }

        /** 关闭阶段无需记录。 */
        @Override
        public void flush(Collection<FurnaceData> data) {
        }

        /** 内存仓库没有资源。 */
        @Override
        public void close() {
        }
    }

    /** 提供可观察扣款和退款次数的 Vault 测试后端。 */
    private static final class FakeGateway implements PaymentGateway {
        private double balance;
        private int withdrawals;
        private int refunds;

        /** 创建指定余额。 */
        private FakeGateway(double balance) {
            this.balance = balance;
        }

        /** 测试后端模拟 Vault。 */
        @Override
        public PaymentProvider provider() {
            return PaymentProvider.VAULT;
        }

        /** 测试后端始终可用。 */
        @Override
        public boolean available() {
            return true;
        }

        /** 返回测试余额。 */
        @Override
        public double balance(OfflinePlayer player) {
            return balance;
        }

        /** 扣除余额并记录调用。 */
        @Override
        public boolean withdraw(OfflinePlayer player, double amount) {
            withdrawals++;
            if (balance < amount) return false;
            balance -= amount;
            return true;
        }

        /** 补偿余额并记录调用。 */
        @Override
        public boolean refund(OfflinePlayer player, double amount) {
            refunds++;
            balance += amount;
            return true;
        }
    }
}
