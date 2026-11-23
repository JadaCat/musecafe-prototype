package com.musecafe.loyalty.service;

import com.musecafe.common.MetricSummary;
import com.musecafe.common.Money;
import com.musecafe.loyalty.model.Tier;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * FC-08 loyalty contract (UML D6). {@code customerId} is the FC-01 customer profile ID.
 * <ul>
 *   <li>{@link #awardPoints}, {@link #redeemReward} and {@link #reverseForReference} join the caller's transaction
 *       (the order service owns it); all three are idempotent per reference.</li>
 *   <li>Not enrolled: awardPoints returns 0, reverseForReference does nothing, findRedemption is empty,
 *       redeemReward / getPointsBalance / getTier throw NotFoundException.</li>
 *   <li>enrollCustomer is idempotent (returns the existing ID). Reward administration needs MANAGER and is audited.</li>
 * </ul>
 */
public interface LoyaltyService {

    UUID enrollCustomer(UUID customerId);

    boolean isEnrolled(UUID customerId);

    int getPointsBalance(UUID customerId);

    Tier getTier(UUID customerId);

    int awardPoints(UUID customerId, Money amountPaid, UUID referenceId);

    RedemptionQuote quoteRedemption(UUID customerId, UUID rewardId, Money orderSubtotal);

    RedemptionResult redeemReward(UUID customerId, UUID rewardId, UUID orderId, Money orderSubtotal);

    Optional<RedemptionResult> findRedemption(UUID customerId, UUID referenceId);

    void reverseForReference(UUID customerId, UUID referenceId, String reason);

    UUID createReward(String name, String description, int pointsCost, Money discountAmount, UUID createdByAccountId);

    void deactivateReward(UUID rewardId, UUID deactivatedByAccountId);

    List<RewardSummary> listAvailableRewards(UUID customerId);

    MetricSummary getLoyaltySummary(LocalDate from, LocalDate to);
}
