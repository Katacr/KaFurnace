package org.katacr.kafurnace.economy;

import org.bukkit.OfflinePlayer;
import org.katacr.kafurnace.upgrade.PaymentProvider;

/** 抽象一个可检查余额、扣款和补偿退款的可选经济提供者。 */
public interface PaymentGateway {
    /** 返回该适配器对应的 upgrades.yml 提供者。 */
    PaymentProvider provider();

    /** 返回运行服务器当前是否提供可调用的经济 API。 */
    boolean available();

    /** 返回玩家当前余额。 */
    double balance(OfflinePlayer player) throws Exception;

    /** 原子尝试扣除指定金额并返回提供者是否确认成功。 */
    boolean withdraw(OfflinePlayer player, double amount) throws Exception;

    /** 补偿性退还指定金额并返回提供者是否确认成功。 */
    boolean refund(OfflinePlayer player, double amount) throws Exception;
}
