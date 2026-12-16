package com.bookstore;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.entity.exception.InsufficientStockException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CheckoutConcurrencyIntegrationTest extends IntegrationTestSupport {

    @Test
    void singleStockShouldOnlyAllowOneSuccessfulOrderUnderRace() throws Exception {
        Book book = bookRepository.save(Book.builder()
                .title("Last Copy")
                .author("Tester")
                .price(new BigDecimal("15.00"))
                .stock(1)
                .active(true)
                .build());

        User userOne = userRepository.save(createUser("user1@example.com", "User One"));
        User userTwo = userRepository.save(createUser("user2@example.com", "User Two"));

        Cart cartOne = new Cart();
        cartOne.setUser(userOne);
        cartOne.getItems().add(createCartItem(cartOne, book, 1));
        cartRepository.save(cartOne);

        Cart cartTwo = new Cart();
        cartTwo.setUser(userTwo);
        cartTwo.getItems().add(createCartItem(cartTwo, book, 1));
        cartRepository.save(cartTwo);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> futureOne = executor.submit(() -> {
                start.await();
                try {
                    orderService.createOrder(userOne.getId(), UUID.randomUUID().toString());
                    return true;
                } catch (InsufficientStockException expected) {
                    return false;
                }
            });
            Future<Boolean> futureTwo = executor.submit(() -> {
                start.await();
                try {
                    orderService.createOrder(userTwo.getId(), UUID.randomUUID().toString());
                    return true;
                } catch (InsufficientStockException expected) {
                    return false;
                }
            });

            start.countDown();
            assertThat(List.of(futureOne.get(30, TimeUnit.SECONDS), futureTwo.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
        }

        assertThat(orderRepository.count()).isEqualTo(1);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isZero();
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(userOne.getId()).orElseThrow().getItems().size()
                        + cartRepository.findByUserId(userTwo.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isEqualTo(1);
    }

    @Test
    void simultaneousCheckoutsForOneCartCreateOnlyOneOrderWithoutIdempotencyKey() throws Exception {
        Book book = bookRepository.save(Book.builder()
                .title("Checkout Race")
                .author("Tester")
                .price(new BigDecimal("15.00"))
                .stock(10)
                .active(true)
                .build());
        User user = userRepository.save(createUser("checkout-race@example.com", "Checkout Race User"));
        Cart cart = new Cart();
        cart.setUser(user);
        cart.getItems().add(createCartItem(cart, book, 1));
        cartRepository.save(cart);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> first = executor.submit(() -> {
                start.await();
                try {
                    orderService.createOrder(user.getId(), null);
                    return true;
                } catch (BadRequestException expected) {
                    return false;
                }
            });
            Future<Boolean> second = executor.submit(() -> {
                start.await();
                try {
                    orderService.createOrder(user.getId(), null);
                    return true;
                } catch (BadRequestException expected) {
                    return false;
                }
            });

            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
        }

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId())).hasSize(1);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(9);
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isZero();
    }

    @Test
    void simultaneousCheckoutsWithSameKeyReturnSameOrderAndReserveStockOnce() throws Exception {
        Book book = bookRepository.save(Book.builder().title("Idempotent Checkout").author("Tester")
                .price(new BigDecimal("15.00")).stock(10).active(true).build());
        User user = userRepository.save(createUser("idempotent-race@example.com", "Idempotent User"));
        Cart cart = new Cart();
        cart.setUser(user);
        cart.getItems().add(createCartItem(cart, book, 2));
        cartRepository.save(cart);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<OrderDto> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return orderService.createOrder(user.getId(), "same-key");
            });
            Future<OrderDto> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return orderService.createOrder(user.getId(), "same-key");
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            OrderDto firstOrder = first.get(30, TimeUnit.SECONDS);
            OrderDto secondOrder = second.get(30, TimeUnit.SECONDS);
            assertThat(firstOrder.orderId()).isNotNull().isEqualTo(secondOrder.orderId());
            assertThat(firstOrder.items()).hasSize(1);
            assertThat(secondOrder.items()).isEqualTo(firstOrder.items());
        } finally {
            start.countDown();
            executor.shutdownNow();
        }

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId())).hasSize(1);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(8);
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isZero();
    }
}
