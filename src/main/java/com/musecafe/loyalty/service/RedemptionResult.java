package com.musecafe.loyalty.service;

import com.musecafe.common.Money;
import java.util.Objects;
import java.util.UUID;

/** Immutable result of an active REDEEM entry (UML D6, DTO); {@code discountAmount} is the stored snapshot. */
public final class RedemptionResult {

    private final UUID transactionId;
    private final UUID rewardId;
    private final int pointsRedeemed;
    private final Money discountAmount;

    public RedemptionResult(UUID transactionId, UUID rewardId, int pointsRedeemed, Money discountAmount) {
        this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        this.rewardId = Objects.requireNonNull(rewardId, "rewardId");
        this.pointsRedeemed = pointsRedeemed;
        this.discountAmount = Objects.requireNonNull(discountAmount, "discountAmount");
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getRewardId() {
        return rewardId;
    }

    public int getPointsRedeemed() {
        return pointsRedeemed;
    }

    public Money getDiscountAmount() {
        return discountAmount;
    }
}
