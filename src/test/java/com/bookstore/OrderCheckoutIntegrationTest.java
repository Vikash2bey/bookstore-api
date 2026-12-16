package com.bookstore;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.auth.AuthResponse;
import com.bookstore.dto.auth.RegisterRequest;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.entity.User;
import com.bookstore.entity.exception.InsufficientStockException;
import com.bookstore.service.CartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderCheckoutIntegrationTest extends IntegrationTestSupport {

    @Autowired
    CartService cartService;

    @Test
    void persistedOrdersDefaultToPlacedAndPendingPaymentAndKeepExplicitStatuses() {
        User user = userRepository.save(createUser("defaults@example.com", "Default Status User"));
        Order defaultOrder = Order.builder().user(user).totalAmount(BigDecimal.ZERO).status(null).build();
        Order paidOrder = Order.builder().user(user).totalAmount(BigDecimal.ZERO)
                .status(OrderStatus.CONFIRMED).paymentStatus(PaymentStatus.PAID).build();

        Long defaultId = orderRepository.saveAndFlush(defaultOrder).getId();
        Long paidId = orderRepository.saveAndFlush(paidOrder).getId();

        assertThat(orderRepository.findById(defaultId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(defaultId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(orderRepository.findById(paidId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(orderRepository.findById(paidId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void orderListPagesOnlyCurrentUsersOrdersAndSupportsSorting() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Paging User", "paging@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        User other = userRepository.save(createUser("other-paging@example.com", "Other Paging User"));
        Order first = orderRepository.save(Order.builder().user(user).expiresAt(LocalDateTime.now().plusHours(1)).build());
        Order second = orderRepository.save(Order.builder().user(user).expiresAt(LocalDateTime.now().plusHours(1)).build());
        Order third = orderRepository.save(Order.builder().user(user).expiresAt(LocalDateTime.now().plusHours(1)).build());
        orderRepository.save(Order.builder().user(other).expiresAt(LocalDateTime.now().plusHours(1)).build());

        mockMvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + auth.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].orderId").value(third.getId()))
                .andExpect(jsonPath("$.data.content[2].orderId").value(first.getId()))
                .andExpect(jsonPath("$.data.page.size").value(20))
                .andExpect(jsonPath("$.data.page.totalElements").value(3));
        mockMvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + auth.token())
                        .param("page", "1").param("size", "1").param("sort", "id,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].orderId").value(second.getId()))
                .andExpect(jsonPath("$.data.page.number").value(1))
                .andExpect(jsonPath("$.data.page.totalElements").value(3))
                .andExpect(jsonPath("$.data.page.totalPages").value(3));
        mockMvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + auth.token())
                        .param("page", "3").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.page.totalElements").value(3));
        mockMvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + auth.token())
                        .param("size", "2147483647"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page.size").value(2000));
    }

    @Test
    void addToCartAndCreateOrder() throws Exception {
        Book book = bookRepository.save(Book.builder()
                .title("Effective Java")
                .author("Joshua Bloch")
                .price(new BigDecimal("28.99"))
                .stock(5)
                .active(true)
                .build());

        RegisterRequest request = new RegisterRequest("Bob", "bob@example.com", "password123");

        String registerJson = objectMapper.writeValueAsString(request);
        String registerResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        AuthResponse authResponse = objectMapper.readValue(objectMapper.readTree(registerResponse).path("data").toString(), AuthResponse.class);
        String token = authResponse.token();

        AddCartItemRequest addCartItemRequest = new AddCartItemRequest(book.getId(), 2);

        mockMvc.perform(post("/api/v1/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(addCartItemRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items[0].bookId").value(book.getId().intValue()))
                .andExpect(jsonPath("$.data.items[0].quantity").value(2));

        String orderResponse = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "order-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(57.98))
                .andExpect(jsonPath("$.data.expiresAt").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        long orderId = objectMapper.readTree(orderResponse).path("data").path("orderId").asLong();
        Book updatedBook = bookRepository.findById(book.getId()).orElseThrow();
        updatedBook.setPrice(new BigDecimal("99.00"));
        updatedBook.setTitle("Updated Java");
        updatedBook.setAuthor("Another Author");
        bookRepository.save(updatedBook);
        mockMvc.perform(get("/api/v1/orders/{orderId}", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(28.99))
                .andExpect(jsonPath("$.data.items[0].title").value("Effective Java"))
                .andExpect(jsonPath("$.data.items[0].author").value("Joshua Bloch"))
                .andExpect(jsonPath("$.data.totalAmount").value(57.98));

        String otherUserResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Other", "other@example.com", "password123"))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String otherToken = objectMapper.readValue(objectMapper.readTree(otherUserResponse).path("data").toString(), AuthResponse.class).token();
        mockMvc.perform(get("/api/v1/cart")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
        mockMvc.perform(get("/api/v1/orders/{orderId}", orderId)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .param("paymentMethod", "VISA")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + token)
                        .param("paymentMethod", " visa "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.paymentStatus").value("PAID"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'PAYMENTS'",
                Integer.class)).isZero();

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .param("paymentMethod", "VISA")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.paymentStatus").value("PAID"));
    }

    @Test
    void insufficientStockRollsBackAllInventoryChangesAndRetainsCart() {
        Book available = bookRepository.save(Book.builder().title("Available").author("Tester")
                .price(new BigDecimal("10.00")).stock(2).active(true).build());
        Book unavailable = bookRepository.save(Book.builder().title("Unavailable").author("Tester")
                .price(new BigDecimal("10.00")).stock(0).active(true).build());
        User user = userRepository.save(createUser("stock@example.com", "Stock User"));
        Cart cart = new Cart();
        cart.setUser(user);
        cart.getItems().add(createCartItem(cart, available, 1));
        cart.getItems().add(createCartItem(cart, unavailable, 1));
        cartRepository.save(cart);

        assertThatThrownBy(() -> orderService.createOrder(user.getId(), null))
                .isInstanceOf(InsufficientStockException.class);

        assertThat(bookRepository.findById(available.getId()).orElseThrow().getStock()).isEqualTo(2);
        assertThat(bookRepository.findById(unavailable.getId()).orElseThrow().getStock()).isZero();
        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId())).isEmpty();
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isEqualTo(2);
    }

    @Test
    void bookDeactivatedAfterAddingToCartRejectsCheckoutAndRollsBackAllStockChanges() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Inactive Book User", "inactive-book@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        Book available = bookRepository.save(Book.builder().title("Available").author("Tester")
                .price(BigDecimal.TEN).stock(5).active(true).build());
        Book deactivated = bookRepository.save(Book.builder().title("Deactivated").author("Tester")
                .price(BigDecimal.TEN).stock(5).active(true).build());
        cartService.addItem(auth.userId(), new AddCartItemRequest(available.getId(), 1));
        cartService.addItem(auth.userId(), new AddCartItemRequest(deactivated.getId(), 2));
        deactivated.setActive(false);
        bookRepository.saveAndFlush(deactivated);

        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + auth.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Book is unavailable"));

        assertThat(orderRepository.count()).isZero();
        assertThat(bookRepository.findById(available.getId()).orElseThrow().getStock()).isEqualTo(5);
        Book persistedDeactivated = bookRepository.findById(deactivated.getId()).orElseThrow();
        assertThat(persistedDeactivated.getStock()).isEqualTo(5);
        assertThat(persistedDeactivated.getActive()).isFalse();
        transactionTemplate.executeWithoutResult(status -> {
            Cart cart = cartRepository.findByUserId(auth.userId()).orElseThrow();
            assertThat(cart.getItems()).extracting(item -> item.getBook().getId())
                    .containsExactlyInAnyOrder(available.getId(), deactivated.getId());
            assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactlyInAnyOrder(1, 2);
        });
    }

    @Test
    void insufficientStockReturnsUnprocessableEntity() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Stock User", "stock-http@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        Book book = bookRepository.save(Book.builder().title("Unavailable").author("Tester")
                .price(BigDecimal.TEN).stock(0).active(true).build());
        cartService.addItem(auth.userId(), new AddCartItemRequest(book.getId(), 1));

        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + auth.token()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(
                        "Insufficient stock for book Unavailable. Requested: 1, Available: 0"));
        assertThat(orderRepository.count()).isZero();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isZero();
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(auth.userId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isEqualTo(1);
    }
}
