package com.musecafe.cart.service;

import com.musecafe.cart.model.Cart;
import com.musecafe.cart.model.CartItem;
import com.musecafe.cart.repository.CartConflictException;
import com.musecafe.cart.repository.CartRepository;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.menu.service.MenuItemSummary;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link CartService} on the {@link CartRepository} and {@link MenuService} (Milestone 2 P3).
 * <p>
 * <b>No lost updates.</b> Every change runs in one transaction that first loads the customer's open cart with a row
 * lock, so concurrent changes to one cart are applied one after the other. When the customer has no cart yet there is
 * no row to lock: two concurrent first additions may both try to create one, the database lets only one succeed
 * ({@link CartConflictException}), and the other is retried once against the cart that now exists.
 * <p>
 * <b>Menu checks outside the cart transaction.</b> Orderability is checked before the transaction starts, and the
 * view is built after it commits. Inside a transaction the menu repository locks the item row, which would make every
 * customer's cart changes queue up on popular items. Checkout (P5) re-checks orderability when the order is placed.
 */
public class CartServiceImpl implements CartService {

    private final CartRepository cartRepository;
    private final MenuService menuService;
    private final TransactionManager transactionManager;

    public CartServiceImpl(CartRepository cartRepository, MenuService menuService,
                           TransactionManager transactionManager) {
        this.cartRepository = Objects.requireNonNull(cartRepository, "cartRepository");
        this.menuService = Objects.requireNonNull(menuService, "menuService");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
    }

    @Override
    public CartView getCart(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId");
        return cartRepository.findOpenByCustomer(customerId).map(this::toView).orElseGet(CartView::empty);
    }

    @Override
    public CartView addItem(UUID customerId, UUID menuItemId, int quantity) {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(menuItemId, "menuItemId");
        requireOrderable(menuItemId);
        return toView(changeCreatingIfAbsent(customerId, cart -> cart.addItem(menuItemId, quantity)));
    }

    @Override
    public CartView setItemQuantity(UUID customerId, UUID menuItemId, int quantity) {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(menuItemId, "menuItemId");
        // Read outside the cart transaction (no menu row lock); whether the change raises the quantity is decided under
        // the cart lock, so a concurrent change to the line between the two cannot bypass the check.
        boolean orderable = quantity <= 0 || menuService.isOrderable(menuItemId);
        Cart cart = inTransaction(() -> {
            Cart open = requireOpenCart(customerId, menuItemId);
            CartItem line = open.findItem(menuItemId).orElseThrow(() -> new NotFoundException("CartItem", menuItemId));
            if (quantity > line.getQuantity() && !orderable) {
                throw new IllegalStateException("Menu item is not available; its quantity can only be lowered: "
                        + menuItemId);
            }
            open.setQuantity(menuItemId, quantity);
            return cartRepository.save(open);
        });
        return toView(cart);
    }

    @Override
    public CartView removeItem(UUID customerId, UUID menuItemId) {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(menuItemId, "menuItemId");
        Cart cart = inTransaction(() -> {
            Cart open = requireOpenCart(customerId, menuItemId);
            open.removeItem(menuItemId);
            return cartRepository.save(open);
        });
        return toView(cart);
    }

    @Override
    public CartView clear(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId");
        Optional<Cart> cart = inTransaction(() -> {
            Optional<Cart> open = cartRepository.findOpenByCustomer(customerId);
            open.ifPresent(c -> {
                c.clear();
                cartRepository.save(c);
            });
            return open;
        });
        return cart.map(this::toView).orElseGet(CartView::empty);
    }

    @Override
    public CheckedOutCart checkOut(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId");
        return inTransaction(() -> {                       // joins the caller's (checkout) transaction
            Cart cart = cartRepository.findOpenByCustomer(customerId)
                    .filter(c -> !c.isEmpty())
                    .orElseThrow(() -> new EmptyCartException("The cart is empty"));
            cart.markCheckedOut();
            cartRepository.save(cart);
            return new CheckedOutCart(cart.getId(), cart.getItems());
        });
    }

    // ------------------------------------------------------------------ internals

    /** Applies the change to the locked open cart, creating it if needed; retried once if a cart was created concurrently. */
    private Cart changeCreatingIfAbsent(UUID customerId, Consumer<Cart> change) {
        Supplier<Cart> work = () -> {
            Cart cart = cartRepository.findOpenByCustomer(customerId).orElseGet(() -> new Cart(customerId));
            change.accept(cart);
            return cartRepository.save(cart);
        };
        try {
            return inTransaction(work);
        } catch (CartConflictException createdConcurrently) {
            return inTransaction(work);          // the cart now exists: lock it and apply the change to it
        }
    }

    private Cart requireOpenCart(UUID customerId, UUID menuItemId) {
        return cartRepository.findOpenByCustomer(customerId)
                .orElseThrow(() -> new NotFoundException("CartItem", menuItemId));
    }

    /**
     * @throws NotFoundException     if the item does not exist
     * @throws IllegalStateException if it is unavailable or retired
     */
    private void requireOrderable(UUID menuItemId) {
        MenuItemSummary item = menuService.getMenuItemSummary(menuItemId);
        if (!item.isOrderable()) {
            throw new IllegalStateException("Menu item is not available: " + item.getName());
        }
    }

    /** The cart at current menu prices; lines that cannot be ordered now are shown but not counted in the subtotal. */
    private CartView toView(Cart cart) {
        List<CartView.Line> lines = new ArrayList<>();
        Money subtotal = Money.zero();
        boolean allOrderable = true;
        for (CartItem item : cart.getItems()) {
            MenuItemSummary menuItem = menuService.getMenuItemSummary(item.getMenuItemId());
            Money lineTotal = menuItem.getPrice().multiply(item.getQuantity());
            lines.add(new CartView.Line(item.getMenuItemId(), menuItem.getName(), menuItem.getCategoryName(),
                    menuItem.getPrice(), item.getQuantity(), lineTotal, menuItem.isOrderable()));
            if (menuItem.isOrderable()) {
                subtotal = subtotal.add(lineTotal);
            } else {
                allOrderable = false;
            }
        }
        return new CartView(cart.getId(), List.copyOf(lines), cart.getItemCount(), subtotal, allOrderable);
    }

    /** Begin → work → commit; on any failure (Errors included) roll back and rethrow the original. */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException | Error e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
    }
}
