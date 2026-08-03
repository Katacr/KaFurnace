package org.katacr.kafurnace.upgrade;

import java.math.BigDecimal;
import java.util.Objects;

/** 保存一次购买所需的经济提供者和非负价格。 */
public record PaymentPrice(PaymentProvider provider, double amount) {
    /** 拒绝空提供者、负数、无穷值和 PlayerPoints 小数价格。 */
    public PaymentPrice {
        Objects.requireNonNull(provider, "provider");
        if (!Double.isFinite(amount) || amount < 0.0D) {
            throw new IllegalArgumentException("price must be finite and non-negative");
        }
        if (provider == PaymentProvider.PLAYERPOINTS && amount != Math.rint(amount)) {
            throw new IllegalArgumentException("PlayerPoints price must be an integer");
        }
    }

    /** 返回用于 UI 的无无意义末尾零价格文本。 */
    public String displayAmount() {
        return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }

    /** 返回 PlayerPoints API 所需的整数价格。 */
    public int pointsAmount() {
        if (provider != PaymentProvider.PLAYERPOINTS || amount > Integer.MAX_VALUE) {
            throw new IllegalStateException("price cannot be represented as PlayerPoints");
        }
        return (int) amount;
    }
}
