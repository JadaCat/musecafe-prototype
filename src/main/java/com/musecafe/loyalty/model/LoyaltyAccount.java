package com.musecafe.loyalty.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A customer's points ledger (UML D6). Append-only: entries are never updated or deleted.
 * <ul>
 *   <li>EARN +points (idempotent per referenceId; also raises lifetime points). REDEEM −points, only if the balance
 *       covers it. REVERSAL is the exact inverse of the original: a REDEEM reversal adds the points back; an EARN
 *       reversal removes them (the balance may go negative) and lowers lifetime points.</li>
 *   <li>An active REDEEM is one with no REVERSAL pointing at it. {@link #redeemPoints} returns the active REDEEM for the
 *       same reference and reward (with its stored discount), rejects a different reward, and otherwise creates a new
 *       REDEEM (also after an earlier redemption was reversed).</li>
 *   <li>{@link #reverseTransaction} is a no-op that returns the existing reversal if the entry is already reversed.</li>
 * </ul>
 * Concurrent balance protection is a persistence contract (row lock, conditional REDEEM; see LoyaltyAccountRepository).
 */
public class LoyaltyAccount extends BaseEntity {

    private UUID customerId;
    private int pointsBalance;
    private int lifetimePointsEarned;
    private Tier tier;
    private List<PointsTransaction> transactions;

    public LoyaltyAccount(UUID customerId) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.pointsBalance = 0;
        this.lifetimePointsEarned = 0;
        this.tier = Tier.BRONZE;
        this.transactions = new ArrayList<>();
    }

    /** Adds an EARN entry, or returns the existing EARN for this reference (reversed or not; never earned twice). */
    public PointsTransaction earnPoints(int points, UUID referenceId, String description) {
        Objects.requireNonNull(referenceId, "referenceId");
        Optional<PointsTransaction> existing = transactions.stream()
                .filter(t -> t.getType() == PointsTransactionType.EARN && referenceId.equals(t.getReferenceId()))
                .findFirst();
        if (existing.isPresent()) {
            return existing.get();
        }
        PointsTransaction earn = new PointsTransaction(PointsTransactionType.EARN, points, referenceId, null, null,
                description, null);
        pointsBalance = Math.addExact(pointsBalance, points);
        lifetimePointsEarned = Math.addExact(lifetimePointsEarned, points);
        transactions.add(earn);
        recalculateTier();
        markUpdated();
        return earn;
    }

    public PointsTransaction redeemPoints(int points, UUID rewardId, UUID referenceId, Money discountAmount) {
        Objects.requireNonNull(rewardId, "rewardId");
        Objects.requireNonNull(referenceId, "referenceId");
        Optional<PointsTransaction> active = findTransaction(PointsTransactionType.REDEEM, referenceId);
        if (active.isPresent()) {
            if (active.get().getRewardId().equals(rewardId)) {
                return active.get();
            }
            throw new ValidationException("A different reward is already redeemed for reference " + referenceId);
        }
        if (discountAmount == null || discountAmount.isZero()) {
            throw new ValidationException("A redemption needs a discount greater than zero");
        }
        if (!canRedeem(points)) {
            throw new ValidationException("Insufficient points: balance " + pointsBalance + ", required " + points);
        }
        PointsTransaction redeem = new PointsTransaction(PointsTransactionType.REDEEM, points, referenceId, rewardId,
                discountAmount, "Reward redeemed", null);
        pointsBalance -= points;
        transactions.add(redeem);
        markUpdated();
        return redeem;
    }

    public PointsTransaction reverseTransaction(UUID transactionId, String reason) {
        PointsTransaction original = transactions.stream().filter(t -> t.getId().equals(transactionId)).findFirst()
                .orElseThrow(() -> new NotFoundException("PointsTransaction", transactionId));
        if (original.getType() == PointsTransactionType.REVERSAL) {
            throw new ValidationException("A reversal cannot itself be reversed");
        }
        Optional<PointsTransaction> existing = transactions.stream()
                .filter(t -> t.getType() == PointsTransactionType.REVERSAL && transactionId.equals(t.getReversedTransactionId()))
                .findFirst();
        if (existing.isPresent()) {
            return existing.get();
        }
        PointsTransaction reversal = new PointsTransaction(PointsTransactionType.REVERSAL, original.getPoints(),
                original.getReferenceId(), null, null, reason, transactionId);
        if (original.getType() == PointsTransactionType.REDEEM) {
            pointsBalance = Math.addExact(pointsBalance, original.getPoints());
        } else {
            pointsBalance = Math.subtractExact(pointsBalance, original.getPoints());
            lifetimePointsEarned = Math.subtractExact(lifetimePointsEarned, original.getPoints());
            recalculateTier();
        }
        transactions.add(reversal);
        markUpdated();
        return reversal;
    }

    /** Latest entry of the type for the reference that has not been reversed. */
    public Optional<PointsTransaction> findTransaction(PointsTransactionType type, UUID referenceId) {
        for (int i = transactions.size() - 1; i >= 0; i--) {
            PointsTransaction t = transactions.get(i);
            if (t.getType() == type && Objects.equals(t.getReferenceId(), referenceId) && !isReversed(t.getId())) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    public boolean isReversed(UUID transactionId) {
        return transactions.stream().anyMatch(t -> t.getType() == PointsTransactionType.REVERSAL
                && transactionId.equals(t.getReversedTransactionId()));
    }

    /** pointsBalance ≥ points; false when the balance is zero or negative, or the points are not positive. */
    public boolean canRedeem(int points) {
        return points > 0 && pointsBalance > 0 && pointsBalance >= points;
    }

    private void recalculateTier() {
        tier = Tier.forPoints(lifetimePointsEarned);
    }

    public List<PointsTransaction> getTransactions() {
        return Collections.unmodifiableList(transactions);
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public int getPointsBalance() {
        return pointsBalance;
    }

    public int getLifetimePointsEarned() {
        return lifetimePointsEarned;
    }

    public Tier getTier() {
        return tier;
    }
}
