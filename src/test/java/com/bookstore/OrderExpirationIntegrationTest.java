package com.bookstore;

import com.bookstore.entity.Book;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.ConflictException;
import com.bookstore.service.PaymentService;
import com.bookstore.service.order.OrderExpirationScheduler;
import com.bookstore.service.order.OrderExpirationService;
import com.bookstore.service.payment.PaymentResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class OrderExpirationIntegrationTest extends IntegrationTestSupport {

    @Autowired
    PaymentService paymentService;

    @Autowired
    OrderExpirationScheduler orderExpirationScheduler;

    @Autowired
    OrderExpirationService orderExpirationService;

    @Test
    void scheduledExpirationRestoresStockOnlyForExpiredPendingOrders() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("expiration@example.com", "Expiration User"));
        User pendingUser = userRepository.save(createUser("pending@example.com", "Pending User"));
        User paidUser = userRepository.save(createUser("paid@example.com", "Paid User"));
        Long expiredId = createOrderForBook(user, book);
        Long pendingId = createOrderForBook(pendingUser, book);
        Long paidId = createOrderForBook(paidUser, book);
        paymentService.payForOrder(paidUser.getId(), paidId, "VISA");

        assertThat(orderRepository.findById(pendingId).orElseThrow().getExpiresAt())
                .isAfter(LocalDateTime.now().plusSeconds(100))
                .isBefore(LocalDateTime.now().plusSeconds(121));
        setExpiry(expiredId, LocalDateTime.now().minusMinutes(1));
        setExpiry(paidId, LocalDateTime.now().minusMinutes(1));
        orderExpirationScheduler.expireOrders();
        orderExpirationScheduler.expireOrders();

        assertThat(orderRepository.findById(expiredId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(expiredId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(orderRepository.findById(pendingId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(pendingId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(orderRepository.findById(paidId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(orderRepository.findById(paidId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(3);
    }

    @Test
    void paymentAfterDeadlineExpiresOrderWithoutWaitingForScheduler() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("late@example.com", "Late User"));
        Long orderId = createOrderForBook(user, book);
        setExpiry(orderId, LocalDateTime.now().minusSeconds(1));

        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("expired");
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        User anotherUser = userRepository.save(createUser("next@example.com", "Next User"));
        Long nextOrderId = createOrderForBook(anotherUser, book);
        assertThat(orderRepository.findById(nextOrderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PLACED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
    }

    @Test
    void legacyPendingOrdersWithoutExpiryAreReleased() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("legacy@example.com", "Legacy User"));
        Long orderId = createOrderForBook(user, book);
        jdbcTemplate.update("UPDATE \"orders\" SET \"expires_at\" = NULL, \"createdAt\" = ? WHERE \"id\" = ?",
                LocalDateTime.now().minusMinutes(3), orderId);

        orderExpirationScheduler.expireOrders();

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
    }

    @Test
    void concurrentPaymentAndExpirationReleaseStockOnce() throws Exception {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("race@example.com", "Race User"));
        Long orderId = createOrderForBook(user, book);
        setExpiry(orderId, LocalDateTime.now().minusSeconds(1));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> payment = executor.submit(() -> {
                start.await();
                assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                        .isInstanceOf(BadRequestException.class);
                return null;
            });
            Future<?> expiration = executor.submit(() -> {
                start.await();
                orderExpirationService.expireOrder(orderId);
                return null;
            });
            start.countDown();
            payment.get(30, TimeUnit.SECONDS);
            expiration.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
    }

    @Test
    void paymentDoesNotHoldLockDuringProviderCallAndExpirationDoesNotReleaseStock() throws Exception {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("payrace@example.com", "Payment Race User"));
        Long orderId = createOrderForBook(user, book);
        LocalDateTime deadline = LocalDateTime.now().plusSeconds(4);
        setExpiry(orderId, deadline);
        CountDownLatch charging = new CountDownLatch(1);
        CountDownLatch finishCharge = new CountDownLatch(1);
        when(cardPaymentGateway.charge(any(), any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            charging.countDown();
            if (!finishCharge.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Payment was not released");
            }
            return new PaymentResult(true, "Payment successful", "simulated-transaction");
        });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> payment = executor.submit(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"));
            assertThat(charging.await(5, TimeUnit.SECONDS)).isTrue();
            while (LocalDateTime.now().isBefore(deadline)) {
                Thread.sleep(25);
            }
            Future<?> expiration = executor.submit(() -> orderExpirationService.expireOrder(orderId));
            expiration.get(5, TimeUnit.SECONDS);
            assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                    .isEqualTo(OrderStatus.PLACED);
            assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                    .isEqualTo(PaymentStatus.IN_PROGRESS);
            assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
            assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                    .isInstanceOf(ConflictException.class);
            finishCharge.countDown();
            payment.get(20, TimeUnit.SECONDS);
        } finally {
            finishCharge.countDown();
            executor.shutdownNow();
        }

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
    }
}
