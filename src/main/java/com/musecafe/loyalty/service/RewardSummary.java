package com.musecafe.loyalty.service;

import com.musecafe.common.Money;
import java.util.Objects;
import java.util.UUID;

/** Immutable reward view for a customer (UML D6, DTO). {@code redeemable}: active and the customer can afford it. */
public final class RewardSummary {

    private final UUID rewardId;
    private final String name;
    private final int pointsCost;
    private final Money discountAmount;
    private final boolean redeemable;

    public RewardSummary(UUID rewardId, String name, int pointsCost, Money discountAmount, boolean redeemable) {
        this.rewardId = Objects.requireNonNull(rewardId, "rewardId");
        this.name = name;
        this.pointsCost = pointsCost;
        this.discountAmount = discountAmount;
        this.redeemable = redeemable;
    }

    public UUID getRewardId() {
        return rewardId;
    }

    public String getName() {
        return name;
    }

    public int getPointsCost() {
        return pointsCost;
    }

    public Money getDiscountAmount() {
        return discountAmount;
    }

    public boolean isRedeemable() {
        return redeemable;
    }
}
