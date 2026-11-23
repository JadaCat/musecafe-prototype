package com.musecafe.loyalty.repository;

import com.musecafe.loyalty.model.LoyaltyAccount;
import com.musecafe.middleware.data.Repository;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for loyalty accounts and their ledger (UML D6). Implementation: IC1.
 * <ul>
 *   <li>{@code findByCustomerId} inside an active transaction locks the account row ({@code FOR UPDATE}), which
 *       serialises all balance changes for the customer.</li>
 *   <li>{@code save}: inserts new ledger entries if absent; the balance changes only by the rows actually inserted;
 *       a REDEEM insert is conditional ({@code points_balance >= :points}); EARN and REVERSAL are unconditional;
 *       lifetime points change for EARN and EARN reversals. Returns an instance carrying the database balance.</li>
 *   <li>Database: unique customer_id; partial unique (account, reference_id) for EARN; unique
 *       reversed_transaction_id; a persistence-only redemption_seq with unique (account, reference_id, redemption_seq)
 *       for REDEEM (guards concurrent duplicates; the "new redemption only after reversal" rule is enforced under the
 *       row lock).</li>
 * </ul>
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-16):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface LoyaltyAccountRepository extends Repository<LoyaltyAccount, UUID> {

    Optional<LoyaltyAccount> findByCustomerId(UUID customerId);
}
