package com.musecafe.loyalty.repository;

import com.musecafe.loyalty.model.Reward;
import com.musecafe.middleware.data.Repository;
import java.util.List;
import java.util.UUID;

/**
 * Persistence contract for rewards (UML D6). Implementation: IC1. {@code findActive}: active rewards only.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface RewardRepository extends Repository<Reward, UUID> {

    List<Reward> findActive();
}
