package com.musecafe.loyalty.service;

import com.musecafe.account.service.AccountService;
import com.musecafe.common.MetricSummary;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.loyalty.model.LoyaltyAccount;
import com.musecafe.loyalty.model.PointsTransaction;
import com.musecafe.loyalty.model.PointsTransactionType;
import com.musecafe.loyalty.model.Reward;
import com.musecafe.loyalty.model.Tier;
import com.musecafe.loyalty.repository.LoyaltyAccountRepository;
import com.musecafe.loyalty.repository.RewardRepository;
import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * FC-08 service implementation (UML D6).
 * <ul>
 *   <li>awardPoints / redeemReward / reverseForReference join the caller's transaction; the account row lock from
 *       {@code findByCustomerId} serialises balance changes (persistence contract).</li>
 *   <li>Points = floor(amountPaid × {@value #POINTS_PER_CURRENCY_UNIT}) using BigDecimal (FLOOR).</li>
 *   <li>Reward administration: requireRole(actor, MANAGER) from stored account state, plus audit.</li>
 * </ul>
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-11, PH-16, PH-17):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class LoyaltyServiceImpl implements LoyaltyService {

    private static final int POINTS_PER_CURRENCY_UNIT = 10;

    private final LoyaltyAccountRepository accountRepository;
    private final RewardRepository rewardRepository;
    private final AccountService accountService;
    private final TransactionManager transactionManager;
    private final AuditLogger auditLogger;

    public LoyaltyServiceImpl(LoyaltyAccountRepository accountRepository, RewardRepository rewardRepository,
                              AccountService accountService, TransactionManager transactionManager,
                              AuditLogger auditLogger) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository");
        this.rewardRepository = Objects.requireNonNull(rewardRepository, "rewardRepository");
        this.accountService = Objects.requireNonNull(accountService, "accountService");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
    }

    /** Idempotent: returns the existing loyalty account ID. Only an active customer can be newly enrolled. */
    @Override
    public UUID enrollCustomer(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId");
        return inTransaction(() -> {
            Optional<LoyaltyAccount> existing = accountRepository.findByCustomerId(customerId);
            if (existing.isPresent()) {
                return existing.get().getId();
            }
            if (!accountService.isActiveCustomer(customerId)) {
                throw new ValidationException("Only an active customer can join the loyalty programme");
            }
            LoyaltyAccount account = accountRepository.save(new LoyaltyAccount(customerId));
            auditLogger.record(new AuditEntry(null, AuditAction.CREATE, "LoyaltyAccount", account.getId(),
                    "Customer " + customerId + " enrolled"));
            return account.getId();
        });
    }

    @Override
    public boolean isEnrolled(UUID customerId) {
        return accountRepository.findByCustomerId(customerId).isPresent();
    }

    @Override
    public int getPointsBalance(UUID customerId) {
        return findAccount(customerId).getPointsBalance();
    }

    @Override
    public Tier getTier(UUID customerId) {
        return findAccount(customerId).getTier();
    }

    /**
     * Awards points once per reference. Returns the points currently awarded for the reference: 0 if not enrolled,
     * if the amount earns nothing, or if the earlier award was reversed (never re-activated).
     */
    @Override
    public int awardPoints(UUID customerId, Money amountPaid, UUID referenceId) {
        Objects.requireNonNull(amountPaid, "amountPaid");
        Objects.requireNonNull(referenceId, "referenceId");
        return inTransaction(() -> {
            Optional<LoyaltyAccount> found = accountRepository.findByCustomerId(customerId);   // locks the row
            if (found.isEmpty()) {
                return 0;
            }
            LoyaltyAccount account = found.get();
            Optional<PointsTransaction> existing = account.getTransactions().stream()
                    .filter(t -> t.getType() == PointsTransactionType.EARN && referenceId.equals(t.getReferenceId()))
                    .findFirst();
            if (existing.isPresent()) {
                return account.isReversed(existing.get().getId()) ? 0 : existing.get().getPoints();
            }
            int points = calculatePointsFor(amountPaid);
            if (points == 0) {
                return 0;
            }
            PointsTransaction earn = account.earnPoints(points, referenceId, "Points for " + referenceId);
            accountRepository.save(account);
            return earn.getPoints();
        });
    }

    /** Side-effect free. Throws NotFoundException for an unknown reward; every other problem gives an ineligible quote. */
    @Override
    public RedemptionQuote quoteRedemption(UUID customerId, UUID rewardId, Money orderSubtotal) {
        Objects.requireNonNull(orderSubtotal, "orderSubtotal");
        Reward reward = findReward(rewardId);
        Money discount = reward.calculateDiscount(orderSubtotal);
        String reason = null;
        if (!reward.isActive()) {
            reason = "Reward is no longer available";
        } else {
            Optional<LoyaltyAccount> account = accountRepository.findByCustomerId(customerId);
            if (account.isEmpty()) {
                reason = "Customer is not enrolled in the loyalty programme";
            } else if (discount.isZero()) {
                reason = "Order subtotal must be greater than zero";
            } else if (!account.get().canRedeem(reward.getPointsCost())) {
                reason = "Insufficient points: balance " + account.get().getPointsBalance() + ", required "
                        + reward.getPointsCost();
            }
        }
        return new RedemptionQuote(rewardId, reward.getPointsCost(), discount, reason == null, reason);
    }

    /**
     * Joins the caller's transaction. An active redemption for the same order and reward is returned unchanged (stored
     * discount, no new entry, even if the reward was deactivated since); a different reward is rejected; otherwise the
     * reward must be active and affordable, and a new REDEEM entry is written.
     */
    @Override
    public RedemptionResult redeemReward(UUID customerId, UUID rewardId, UUID orderId, Money orderSubtotal) {
        Objects.requireNonNull(rewardId, "rewardId");
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(orderSubtotal, "orderSubtotal");
        return inTransaction(() -> {
            LoyaltyAccount account = findAccount(customerId);                                  // locks the row
            Optional<PointsTransaction> active = account.findTransaction(PointsTransactionType.REDEEM, orderId);
            if (active.isPresent()) {
                if (!active.get().getRewardId().equals(rewardId)) {
                    throw new ValidationException("A different reward is already redeemed for order " + orderId);
                }
                return toResult(active.get());
            }
            Reward reward = findReward(rewardId);
            if (!reward.isActive()) {
                throw new ValidationException("Reward is no longer available");
            }
            Money discount = reward.calculateDiscount(orderSubtotal);
            PointsTransaction redeem = account.redeemPoints(reward.getPointsCost(), rewardId, orderId, discount);
            accountRepository.save(account);                                                   // conditional REDEEM
            return toResult(redeem);
        });
    }

    @Override
    public Optional<RedemptionResult> findRedemption(UUID customerId, UUID referenceId) {
        return accountRepository.findByCustomerId(customerId)
                .flatMap(a -> a.findTransaction(PointsTransactionType.REDEEM, referenceId))
                .map(this::toResult);
    }

    /**
     * Joins the caller's transaction. Reverses the active REDEEM and the active EARN for the reference, if any.
     * Idempotent; nothing happens if the customer is not enrolled or nothing is active.
     */
    @Override
    public void reverseForReference(UUID customerId, UUID referenceId, String reason) {
        Objects.requireNonNull(referenceId, "referenceId");
        inTransaction(() -> {
            Optional<LoyaltyAccount> found = accountRepository.findByCustomerId(customerId);   // locks the row
            if (found.isEmpty()) {
                return null;
            }
            LoyaltyAccount account = found.get();
            StringBuilder reversed = new StringBuilder();
            for (PointsTransactionType type : Arrays.asList(PointsTransactionType.REDEEM, PointsTransactionType.EARN)) {
                Optional<PointsTransaction> active = account.findTransaction(type, referenceId);
                if (active.isPresent()) {
                    account.reverseTransaction(active.get().getId(), reason);
                    reversed.append(reversed.length() == 0 ? "" : ", ").append(type).append(' ')
                            .append(active.get().getPoints());
                }
            }
            if (reversed.length() > 0) {
                accountRepository.save(account);
                auditLogger.record(new AuditEntry(null, AuditAction.UPDATE, "LoyaltyAccount", account.getId(),
                        "Reversed " + reversed + " for reference " + referenceId + ": " + reason));
            }
            return null;
        });
    }

    @Override
    public UUID createReward(String name, String description, int pointsCost, Money discountAmount,
                             UUID createdByAccountId) {
        return inTransaction(() -> {
            requireRole(createdByAccountId, Role.MANAGER);
            Reward reward = rewardRepository.save(new Reward(name, description, pointsCost, discountAmount));
            auditLogger.record(new AuditEntry(createdByAccountId, AuditAction.CREATE, "Reward", reward.getId(),
                    "Reward created: " + reward.getName() + " (" + pointsCost + " points, " + discountAmount + ")"));
            return reward.getId();
        });
    }

    @Override
    public void deactivateReward(UUID rewardId, UUID deactivatedByAccountId) {
        inTransaction(() -> {
            requireRole(deactivatedByAccountId, Role.MANAGER);
            Reward reward = findReward(rewardId);
            if (reward.isActive()) {
                reward.deactivate();
                rewardRepository.save(reward);
                auditLogger.record(new AuditEntry(deactivatedByAccountId, AuditAction.UPDATE, "Reward", rewardId,
                        "Reward deactivated: " + reward.getName()));
            }
            return null;
        });
    }

    /** Active rewards by points cost. {@code redeemable} is false when customerId is null or not enrolled. */
    @Override
    public List<RewardSummary> listAvailableRewards(UUID customerId) {
        Optional<LoyaltyAccount> account = customerId == null ? Optional.empty()
                : accountRepository.findByCustomerId(customerId);
        return rewardRepository.findActive().stream()
                .sorted(Comparator.comparingInt(Reward::getPointsCost))
                .map(r -> new RewardSummary(r.getId(), r.getName(), r.getPointsCost(), r.getDiscountAmount(),
                        r.isActive() && account.map(a -> a.canRedeem(r.getPointsCost())).orElse(false)))
                .collect(Collectors.toList());
    }

    /**
     * Ledger activity in [from 00:00, (to + 1) 00:00): {@code pointsEarned}, {@code pointsRedeemed},
     * {@code pointsReversed.EARN}, {@code pointsReversed.REDEEM}, {@code netPointsChange}, {@code discountRedeemed},
     * {@code discountReversed}, {@code transactionCount.<TYPE>}. Current state as of the call (not historical):
     * {@code current.enrolledAccounts}, {@code current.outstandingPoints}, {@code current.accountsWithNegativeBalance},
     * {@code current.negativeBalanceTotal}, {@code current.tierCount.<TIER>}. Uses {@code findAll()} (PH-17).
     */
    @Override
    public MetricSummary getLoyaltySummary(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ValidationException("Start date must not be after end date");
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        for (String key : Arrays.asList("pointsEarned", "pointsRedeemed", "pointsReversed.EARN", "pointsReversed.REDEEM",
                "netPointsChange", "discountRedeemed", "discountReversed")) {
            m.put(key, BigDecimal.ZERO);
        }
        for (PointsTransactionType type : PointsTransactionType.values()) {
            m.put("transactionCount." + type, BigDecimal.ZERO);
        }
        m.put("current.enrolledAccounts", BigDecimal.ZERO);
        m.put("current.outstandingPoints", BigDecimal.ZERO);
        m.put("current.accountsWithNegativeBalance", BigDecimal.ZERO);
        m.put("current.negativeBalanceTotal", BigDecimal.ZERO);
        for (Tier tier : Tier.values()) {
            m.put("current.tierCount." + tier, BigDecimal.ZERO);
        }
        for (LoyaltyAccount account : accountRepository.findAll()) {
            Map<UUID, PointsTransaction> byId = account.getTransactions().stream()
                    .collect(Collectors.toMap(PointsTransaction::getId, t -> t));
            for (PointsTransaction t : account.getTransactions()) {
                if (t.getCreatedAt().isBefore(start) || !t.getCreatedAt().isBefore(end)) {
                    continue;
                }
                BigDecimal points = BigDecimal.valueOf(t.getPoints());
                m.merge("transactionCount." + t.getType(), BigDecimal.ONE, BigDecimal::add);
                if (t.getType() == PointsTransactionType.EARN) {
                    m.merge("pointsEarned", points, BigDecimal::add);
                    m.merge("netPointsChange", points, BigDecimal::add);
                } else if (t.getType() == PointsTransactionType.REDEEM) {
                    m.merge("pointsRedeemed", points, BigDecimal::add);
                    m.merge("netPointsChange", points.negate(), BigDecimal::add);
                    m.merge("discountRedeemed", t.getDiscountAmount().getAmount(), BigDecimal::add);
                } else {
                    PointsTransaction original = byId.get(t.getReversedTransactionId());
                    boolean ofEarn = original != null && original.getType() == PointsTransactionType.EARN;
                    m.merge(ofEarn ? "pointsReversed.EARN" : "pointsReversed.REDEEM", points, BigDecimal::add);
                    m.merge("netPointsChange", ofEarn ? points.negate() : points, BigDecimal::add);
                    if (!ofEarn && original != null) {
                        m.merge("discountReversed", original.getDiscountAmount().getAmount(), BigDecimal::add);
                    }
                }
            }
            m.merge("current.enrolledAccounts", BigDecimal.ONE, BigDecimal::add);
            m.merge("current.outstandingPoints", BigDecimal.valueOf(account.getPointsBalance()), BigDecimal::add);
            m.merge("current.tierCount." + account.getTier(), BigDecimal.ONE, BigDecimal::add);
            if (account.getPointsBalance() < 0) {
                m.merge("current.accountsWithNegativeBalance", BigDecimal.ONE, BigDecimal::add);
                m.merge("current.negativeBalanceTotal", BigDecimal.valueOf(account.getPointsBalance()), BigDecimal::add);
            }
        }
        return new MetricSummary("loyalty", from, to, m);
    }

    private int calculatePointsFor(Money amount) {
        try {
            return amount.getAmount().multiply(BigDecimal.valueOf(POINTS_PER_CURRENCY_UNIT))
                    .setScale(0, RoundingMode.FLOOR).intValueExact();
        } catch (ArithmeticException e) {
            throw new ValidationException("Amount too large to convert to points: " + amount);
        }
    }

    private LoyaltyAccount findAccount(UUID customerId) {
        return accountRepository.findByCustomerId(customerId)
                .orElseThrow(() -> new NotFoundException("LoyaltyAccount", customerId));
    }

    private Reward findReward(UUID rewardId) {
        return rewardRepository.findById(rewardId).orElseThrow(() -> new NotFoundException("Reward", rewardId));
    }

    /** Re-checked from stored account state (active account holding one of the roles). */
    private void requireRole(UUID accountId, Role... roles) {
        if (accountId == null || Arrays.stream(roles).noneMatch(r -> accountService.hasRole(accountId, r))) {
            throw new AccessDeniedException("Requires one of " + Arrays.toString(roles));
        }
    }

    private RedemptionResult toResult(PointsTransaction redeem) {
        return new RedemptionResult(redeem.getId(), redeem.getRewardId(), redeem.getPoints(), redeem.getDiscountAmount());
    }

    /**
     * Begin → work → commit; on failure, rollback and rethrow the original failure. A rollback failure is attached to
     * it as a suppressed exception rather than replacing it (R-J2-01).
     */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
    }
}
