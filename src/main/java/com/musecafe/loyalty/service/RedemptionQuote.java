package com.musecafe.loyalty.service;

import com.musecafe.common.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable, side-effect-free redemption preview (UML D6, DTO). {@code reason} explains why a quote is not eligible
 * and is {@code null} when it is eligible.
 */
public final class RedemptionQuote {

    private final UUID rewardId;
    private final int pointsCost;
    private final Money discountAmount;
    private final boolean eligible;
    private final String reason;

    public RedemptionQuote(UUID rewardId, int pointsCost, Money discountAmount, boolean eligible, String reason) {
        this.rewardId = Objects.requireNonNull(rewardId, "rewardId");
        this.pointsCost = pointsCost;
        this.discountAmount = discountAmount;
        this.eligible = eligible;
        this.reason = reason;
    }

    public UUID getRewardId() {
        return rewardId;
    }

    public int getPointsCost() {
        return pointsCost;
    }

    public Money getDiscountAmount() {
        return discountAmount;
    }

    public boolean isEligible() {
        return eligible;
    }

    public String getReason() {
        return reason;
    }
}
