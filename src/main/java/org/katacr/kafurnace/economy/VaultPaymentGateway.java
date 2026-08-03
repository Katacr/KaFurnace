package org.katacr.kafurnace.economy;

import java.lang.reflect.Method;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.katacr.kafurnace.upgrade.PaymentProvider;

/** 通过反射桥接可选 Vault Economy，避免 Vault 缺失时产生类加载错误。 */
public final class VaultPaymentGateway implements PaymentGateway {
    /** 返回 Vault 配置标识。 */
    @Override
    public PaymentProvider provider() {
        return PaymentProvider.VAULT;
    }

    /** Vault 插件启用且 Economy 服务已注册时才允许购买。 */
    @Override
    public boolean available() {
        return economy() != null;
    }

    /** 调用 Vault Economy#getBalance(OfflinePlayer)。 */
    @Override
    public double balance(OfflinePlayer player) throws Exception {
        Object economy = requireEconomy();
        return ((Number) method(economy, "getBalance", OfflinePlayer.class).invoke(economy, player)).doubleValue();
    }

    /** 调用 Vault Economy#withdrawPlayer 并读取 EconomyResponse 成功状态。 */
    @Override
    public boolean withdraw(OfflinePlayer player, double amount) throws Exception {
        return transact("withdrawPlayer", player, amount);
    }

    /** 调用 Vault Economy#depositPlayer 作为数据库失败后的补偿退款。 */
    @Override
    public boolean refund(OfflinePlayer player, double amount) throws Exception {
        return transact("depositPlayer", player, amount);
    }

    /** 执行一个 Vault 经济事务并兼容标准 EconomyResponse#transactionSuccess。 */
    private boolean transact(String name, OfflinePlayer player, double amount) throws Exception {
        Object economy = requireEconomy();
        Object response = method(economy, name, OfflinePlayer.class, double.class)
                .invoke(economy, player, amount);
        if (response == null) {
            return false;
        }
        return Boolean.TRUE.equals(response.getClass().getMethod("transactionSuccess").invoke(response));
    }

    /** 返回当前 Vault Economy 服务实例，任何可选依赖异常都视为不可用。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Object economy() {
        try {
            if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                return null;
            }
            Class<?> economyClass = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider registration = Bukkit.getServicesManager().getRegistration((Class) economyClass);
            return registration == null ? null : registration.getProvider();
        } catch (RuntimeException | LinkageError | ClassNotFoundException exception) {
            return null;
        }
    }

    /** 返回当前服务或以明确错误阻止免费降级。 */
    private Object requireEconomy() {
        Object economy = economy();
        if (economy == null) {
            throw new IllegalStateException("Vault Economy provider is unavailable");
        }
        return economy;
    }

    /** 从提供者实现类或其接口解析标准 Vault 方法。 */
    private Method method(Object target, String name, Class<?>... parameters) throws NoSuchMethodException {
        return target.getClass().getMethod(name, parameters);
    }
}
