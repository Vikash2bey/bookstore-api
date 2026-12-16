package com.bookstore;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import com.bookstore.common.constants.PaymentMethod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import com.bookstore.dto.auth.AuthResponse;
import com.bookstore.dto.auth.RegisterRequest;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.ConflictException;
import com.bookstore.service.PaymentService;
import com.bookstore.service.payment.PaymentResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.IllegalTransactionStateException;
import java.math.BigDecimal;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentIntegrationTest extends IntegrationTestSupport {

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void explicitBrandIsChargedAndPersisted(PaymentMethod method) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Brand User", "brand@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Long orderId = createOrderForBook(user, createReservationBook());

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + auth.token())
                        .param("paymentMethod", " " + method.name().toLowerCase(java.util.Locale.ROOT) + " "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentStatus").value("PAID"));

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getPaymentMethod()).isEqualTo(method);
        verify(cardPaymentGateway).charge(any(), org.mockito.ArgumentMatchers.eq(order.getPaymentAttemptId()),
                org.mockito.ArgumentMatchers.eq(method));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"CARD", "WIRE", " "})
    void missingOrUnsupportedMethodCannotStartPayment(String method) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Invalid Brand User", "invalid-brand@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        Long orderId = createOrderForBook(userRepository.findById(auth.userId()).orElseThrow(), createReservationBook());
        var request = post("/api/v1/orders/{orderId}/pay", orderId)
                .header("Authorization", "Bearer " + auth.token());
        if (method != null) {
            request.param("paymentMethod", method);
        }

        mockMvc.perform(request).andExpect(status().isBadRequest());

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getPaymentAttemptId()).isNull();
        verify(cardPaymentGateway, never()).charge(any(), any(), any());
    }

    @Autowired
    PaymentService paymentService;

    @Test
    void unexpectedPaymentErrorsPropagateWithoutGenericExceptionHandler() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Payment User", "error-payment@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Long orderId = createOrderForBook(user, createReservationBook());
        when(cardPaymentGateway.charge(any(), any(), any()))
                .thenThrow(new IllegalStateException("sensitive provider details"));

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .param("paymentMethod", "VISA")
                        .header("Authorization", "Bearer " + auth.token())))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("sensitive provider details");
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.RECONCILIATION_REQUIRED);
    }

    @Test
    void failedPaymentShouldPersistFailureAndRestoreStock() throws Exception {
        Book book = bookRepository.save(Book.builder()
                .title("Payment Test")
                .author("Tester")
                .price(new BigDecimal("15.00"))
                .stock(2)
                .active(true)
                .build());
        String registerResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Payment User", "payment@example.com", "password123"))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = objectMapper.readValue(objectMapper.readTree(registerResponse).path("data").toString(), AuthResponse.class).token();
        User user = userRepository.findByEmail("payment@example.com").orElseThrow();
        Cart cart = new Cart();
        cart.setUser(user);
        cart.getItems().add(createCartItem(cart, book, 1));
        cartRepository.save(cart);

        Long orderId = orderService.createOrder(user.getId(), UUID.randomUUID().toString()).orderId();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(1);

        when(cardPaymentGateway.charge(any(), any(), any()))
                .thenReturn(new PaymentResult(false, "Payment rejected", null));
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + token)
                        .param("paymentMethod", "VISA"))
                .andExpect(status().isBadRequest());

        Order failedOrder = orderRepository.findById(orderId).orElseThrow();
        assertThat(failedOrder.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(failedOrder.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(2);
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(BadRequestException.class);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(2);
    }

    @Test
    void paymentTimeoutRetainsReservationForReconciliationAndCannotBeChargedAgain() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("unknown@example.com", "Unknown Payment User"));
        Long orderId = createOrderForBook(user, book);
        when(cardPaymentGateway.charge(any(), any(), any())).thenThrow(new IllegalStateException("Provider timeout"));

        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(IllegalStateException.class);
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.RECONCILIATION_REQUIRED);
        assertThat(order.getPaymentStartedAt()).isNotNull();
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(ConflictException.class);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.RECONCILIATION_REQUIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, times(1)).charge(any(), any(), any());
    }

    @Test
    void unsupportedPaymentMethodLeavesOrderPendingWithoutStartingAttempt() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("invalid-method@example.com", "Invalid Method User"));
        Long orderId = createOrderForBook(user, book);

        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "WIRE"))
                .isInstanceOf(BadRequestException.class).hasMessage("Unsupported payment method: WIRE");

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getPaymentAttemptId()).isNull();
        assertThat(order.getPaymentStartedAt()).isNull();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, never()).charge(any(), any(), any());
    }

    @Test
    void paymentRejectsAnExistingTransactionBeforeCallingProvider() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("outer-transaction@example.com", "Outer Transaction User"));
        Long orderId = createOrderForBook(user, book);

        transactionTemplate.executeWithoutResult(status -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                    .isInstanceOf(IllegalTransactionStateException.class);
        });
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        verify(cardPaymentGateway, never()).charge(any(), any(), any());
    }
}
