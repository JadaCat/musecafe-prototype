package com.musecafe.cart.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.musecafe.cart.CartTestFixture;
import com.musecafe.cart.model.Cart;
import com.musecafe.cart.model.CartItem;
import com.musecafe.cart.repository.CartRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Concurrent cart changes for one customer, each on its own thread and transaction, against one database: no change
 * is ever lost and there is never more than one open cart.
 */
class CartConcurrencyTest {

    /** Holds the first two lookups at a barrier, so two "first additions" both see that no cart exists yet. */
    static final class RacingCartRepository implements CartRepository {
        private final CartRepository delegate;
        private final AtomicInteger heldLookups = new AtomicInteger();
        volatile CyclicBarrier barrier;

        RacingCartRepository(CartRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<Cart> findOpenByCustomer(UUID customerId) {
            Optional<Cart> result = delegate.findOpenByCustomer(customerId);
            CyclicBarrier b = barrier;
            if (b != null && heldLookups.incrementAndGet() <= 2) {
                try {
                    b.await(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            return result;
        }

        @Override
        public Cart save(Cart entity) {
            return delegate.save(entity);
        }

        @Override
        public Optional<Cart> findById(UUID id) {
            return delegate.findById(id);
        }

        @Override
        public List<Cart> findAll() {
            return delegate.findAll();
        }

        @Override
        public boolean existsById(UUID id) {
            return delegate.existsById(id);
        }
    }

    private final CartTestFixture fx = new CartTestFixture();
    private final RacingCartRepository racing = new RacingCartRepository(fx.carts);
    private final CartServiceImpl carts = new CartServiceImpl(racing, fx.menu, fx.db.transactionManager());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        fx.close();
    }

    private void runAll(List<Callable<Object>> tasks) throws Exception {
        for (Future<Object> future : pool.invokeAll(tasks, 60, TimeUnit.SECONDS)) {
            future.get();                                    // rethrows any failure
        }
    }

    @Test
    void twoSimultaneousFirstAdditionsCreateOneCartAndKeepBothItems() throws Exception {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.50");
        racing.barrier = new CyclicBarrier(2);               // both see "no cart yet" before either creates one

        runAll(List.of(() -> carts.addItem(customer, latte, 2), () -> carts.addItem(customer, muffin, 3)));

        List<Cart> all = fx.carts.findAll();
        assertEquals(1, all.size(), "exactly one open cart");
        Cart cart = all.get(0);
        assertEquals(Set.of(latte, muffin),
                cart.getItems().stream().map(CartItem::getMenuItemId).collect(Collectors.toSet()), "no change lost");
        assertEquals(2, cart.findItem(latte).orElseThrow().getQuantity());
        assertEquals(3, cart.findItem(muffin).orElseThrow().getQuantity());
    }

    @Test
    void manyConcurrentAdditionsToOneCartAreAllKept() throws Exception {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.50");
        carts.addItem(customer, latte, 1);                   // the cart exists: every change locks it

        List<Callable<Object>> tasks = new java.util.ArrayList<>();
        for (int worker = 0; worker < 4; worker++) {
            UUID item = worker % 2 == 0 ? latte : muffin;
            tasks.add(() -> {
                for (int i = 0; i < 10; i++) {
                    carts.addItem(customer, item, 1);
                }
                return null;
            });
        }
        runAll(tasks);

        Cart cart = fx.carts.findOpenByCustomer(customer).orElseThrow();
        assertEquals(21, cart.findItem(latte).orElseThrow().getQuantity(), "1 + 2 workers x 10, none lost");
        assertEquals(20, cart.findItem(muffin).orElseThrow().getQuantity());
        assertEquals(1, fx.carts.findAll().size());
    }

    @Test
    void concurrentAddsAndQuantityChangesSerialiseWithoutLostUpdates() throws Exception {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.50");
        carts.addItem(customer, latte, 1);
        carts.addItem(customer, muffin, 1);

        runAll(List.of(
                () -> {
                    for (int i = 0; i < 15; i++) {
                        carts.addItem(customer, latte, 1);
                    }
                    return null;
                },
                () -> {
                    for (int i = 2; i <= 16; i++) {
                        carts.setItemQuantity(customer, muffin, i);
                    }
                    return null;
                }));

        Cart cart = fx.carts.findOpenByCustomer(customer).orElseThrow();
        assertEquals(16, cart.findItem(latte).orElseThrow().getQuantity(), "no addition overwritten by a quantity change");
        assertEquals(16, cart.findItem(muffin).orElseThrow().getQuantity());
    }
}
