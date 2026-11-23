package com.musecafe.loyalty.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable ledger entry (UML D6). Created only by {@link LoyaltyAccount}; never updated or deleted.
 * EARN and REDEEM carry the order ID as {@code referenceId}; REDEEM also carries the reward and the discount snapshot;
 * REVERSAL carries {@code reversedTransactionId} and the original's reference.
 */
public final class PointsTransaction extends BaseEntity {

    private final PointsTransactionType type;
    private final int points;
    private final UUID referenceId;
    private final UUID rewardId;
    private final Money discountAmount;
    private final String description;
    private final UUID reversedTransactionId;

    PointsTransaction(PointsTransactionType type, int points, UUID referenceId, UUID rewardId, Money discountAmount,
                      String description, UUID reversedTransactionId) {
        this.type = Objects.requireNonNull(type, "type");
        if (points <= 0) {
            throw new ValidationException("Points must be a positive magnitude");
        }
        if (type == PointsTransactionType.REDEEM && (rewardId == null || discountAmount == null)) {
            throw new ValidationException("A redemption needs a reward and a discount amount");
        }
        if (type == PointsTransactionType.REVERSAL && reversedTransactionId == null) {
            throw new ValidationException("A reversal needs the reversed transaction");
        }
        this.points = points;
        this.referenceId = referenceId;
        this.rewardId = rewardId;
        this.discountAmount = discountAmount;
        this.description = description;
        this.reversedTransactionId = reversedTransactionId;
    }

    public PointsTransactionType getType() {
        return type;
    }

    public int getPoints() {
        return points;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public UUID getRewardId() {
        return rewardId;
    }

    public Money getDiscountAmount() {
        return discountAmount;
    }

    public String getDescription() {
        return description;
    }

    public UUID getReversedTransactionId() {
        return reversedTransactionId;
    }
}
