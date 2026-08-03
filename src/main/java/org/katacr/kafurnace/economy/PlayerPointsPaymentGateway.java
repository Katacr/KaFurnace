package org.katacr.kafurnace.economy;

import java.lang.reflect.Method;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.katacr.kafurnace.upgrade.PaymentProvider;

/** 通过反射桥接可选 PlayerPoints API，并保持点券价格为整数。 */
public final class PlayerPointsPaymentGateway implements PaymentGateway {
    /** 返回 PlayerPoints 配置标识。 */
    @Override
    public PaymentProvider provider() {
        return PaymentProvider.PLAYERPOINTS;
    }

    /** PlayerPoints 启用且能够返回 API 实例时才允许购买。 */
    @Override
    public boolean available() {
        return api() != null;
    }

    /** 调用 PlayerPointsAPI#look(UUID) 读取点券余额。 */
    @Override
    public double balance(OfflinePlayer player) throws Exception {
        Object api = requireApi();
        return ((Number) method(api, "look", UUID.class).invoke(api, player.getUniqueId())).doubleValue();
    }

    /** 调用 PlayerPointsAPI#take(UUID, int) 扣除点券。 */
    @Override
    public boolean withdraw(OfflinePlayer player, double amount) throws Exception {
        return invokeBoolean("take", player, amount);
    }

    /** 调用 PlayerPointsAPI#give(UUID, int) 执行补偿退款。 */
    @Override
    public boolean refund(OfflinePlayer player, double amount) throws Exception {
        return invokeBoolean("give", player, amount);
    }

    /** 执行只接受整数点券的 PlayerPoints 事务。 */
    private boolean invokeBoolean(String name, OfflinePlayer player, double amount) throws Exception {
        if (amount != Math.rint(amount) || amount < 0.0D || amount > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("PlayerPoints amount must be an integer");
        }
        Object api = requireApi();
        Object result = method(api, name, UUID.class, int.class)
                .invoke(api, player.getUniqueId(), (int) amount);
        return Boolean.TRUE.equals(result);
    }

    /** 返回当前 PlayerPoints API 实例，插件缺失或 API 不兼容时返回 null。 */
    private Object api() {
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
            if (plugin == null || !plugin.isEnabled()) {
                return null;
            }
            return plugin.getClass().getMethod("getAPI").invoke(plugin);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    /** 返回当前 API 或以明确错误阻止免费降级。 */
    private Object requireApi() {
        Object api = api();
        if (api == null) {
            throw new IllegalStateException("PlayerPoints API is unavailable");
        }
        return api;
    }

    /** 从 PlayerPoints API 实现解析标准方法。 */
    private Method method(Object target, String name, Class<?>... parameters) throws NoSuchMethodException {
        return target.getClass().getMethod(name, parameters);
    }
}
