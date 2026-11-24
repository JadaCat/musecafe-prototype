package com.musecafe.cart.repository;

import com.musecafe.cart.model.Cart;
import com.musecafe.middleware.data.Repository;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for carts and their lines (Milestone 2 P3).
 * <ul>
 *   <li>{@code findOpenByCustomer} and {@code findById} inside an active transaction lock the cart row
 *       ({@code FOR UPDATE}), so read-modify-save sequences on one cart are serialised and no change is lost.</li>
 *   <li>{@code save} stores the cart and replaces its lines with the object's lines.</li>
 *   <li>Database: at most one OPEN cart per customer. Creating a second one raises {@link CartConflictException};
 *       the caller reloads the cart that now exists and applies its change to it.</li>
 * </ul>
 */
public interface CartRepository extends Repository<Cart, UUID> {

    Optional<Cart> findOpenByCustomer(UUID customerId);
}
