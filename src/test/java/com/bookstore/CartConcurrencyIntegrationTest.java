package com.bookstore;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.User;
import com.bookstore.service.CartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CartConcurrencyIntegrationTest extends IntegrationTestSupport {

    @Autowired
    CartService cartService;

    @Test
    void simultaneousCheckoutAndCartAdditionDoNotLoseAddedItem() throws Exception {
        Book original = bookRepository.save(Book.builder().title("Original").author("Tester")
                .price(new BigDecimal("10.00")).stock(5).active(true).build());
        Book added = bookRepository.save(Book.builder().title("Added").author("Tester")
                .price(new BigDecimal("12.00")).stock(5).active(true).build());
        User user = userRepository.save(createUser("cart-checkout-race@example.com", "Race User"));
        Cart cart = new Cart();
        cart.setUser(user);
        cart.getItems().add(createCartItem(cart, original, 1));
        cartRepository.save(cart);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        OrderDto order;
        try {
            Future<OrderDto> checkout = executor.submit(() -> {
                ready.countDown();
                start.await();
                return orderService.createOrder(user.getId(), null);
            });
            Future<?> addition = executor.submit(() -> {
                ready.countDown();
                start.await();
                return cartService.addItem(user.getId(), new AddCartItemRequest(added.getId(), 1));
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            order = checkout.get(30, TimeUnit.SECONDS);
            addition.get(30, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }

        List<Long> orderedBookIds = order.items().stream().map(item -> item.bookId()).toList();
        List<Long> cartBookIds = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().stream()
                        .map(item -> item.getBook().getId()).toList());
        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId())).hasSize(1);
        assertThat(orderedBookIds).contains(original.getId());
        assertThat(cartBookIds).doesNotContain(original.getId());
        if (orderedBookIds.contains(added.getId())) {
            assertThat(cartBookIds).isEmpty();
            assertThat(bookRepository.findById(added.getId()).orElseThrow().getStock()).isEqualTo(4);
        } else {
            assertThat(cartBookIds).containsExactly(added.getId());
            assertThat(bookRepository.findById(added.getId()).orElseThrow().getStock()).isEqualTo(5);
        }
        assertThat(bookRepository.findById(original.getId()).orElseThrow().getStock()).isEqualTo(4);
    }

    @Test
    void simultaneousFirstCartUpdatesCreateOneCartAndKeepBothItems() throws Exception {
        Book firstBook = bookRepository.save(Book.builder()
                .title("First Cart Item")
                .author("Tester")
                .price(new BigDecimal("10.00"))
                .stock(5)
                .active(true)
                .build());
        Book secondBook = bookRepository.save(Book.builder()
                .title("Second Cart Item")
                .author("Tester")
                .price(new BigDecimal("12.00"))
                .stock(5)
                .active(true)
                .build());
        User user = userRepository.save(createUser("cart-race@example.com", "Cart Race User"));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> first = executor.submit(() -> {
                start.await();
                cartService.addItem(user.getId(), new AddCartItemRequest(firstBook.getId(), 1));
                return null;
            });
            Future<?> second = executor.submit(() -> {
                start.await();
                cartService.addItem(user.getId(), new AddCartItemRequest(secondBook.getId(), 1));
                return null;
            });

            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        Integer itemCount = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(itemCount).isEqualTo(2);
        assertThat(cartRepository.findAll()).hasSize(1);
    }
}
