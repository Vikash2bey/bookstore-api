package com.bookstore;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.OrderDto;
import com.bookstore.dto.auth.AuthResponse;
import com.bookstore.dto.auth.RegisterRequest;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.common.constants.Role;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.ConflictException;
import com.bookstore.entity.exception.InsufficientStockException;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.OrderService;
import com.bookstore.service.CartService;
import com.bookstore.service.PaymentService;
import com.bookstore.service.order.OrderExpirationScheduler;
import com.bookstore.service.order.OrderExpirationService;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.PaymentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.bookstore.security.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.security.jwt.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.orders.reservation-duration=PT2M",
        "app.orders.expiration-check-interval=PT1H"
})
@ActiveProfiles("dev")
class BookstoreApiIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Environment environment;

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderService orderService;

    @Autowired
    private CartService cartService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private OrderExpirationScheduler orderExpirationScheduler;

    @Autowired
    private OrderExpirationService orderExpirationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private CardPaymentGateway cardPaymentGateway;

    @Autowired
    private JwtService jwtService;

    @org.springframework.beans.factory.annotation.Value("${app.security.jwt.secret}")
    private String jwtSecret;

    @BeforeEach
    void setUp() {
        when(cardPaymentGateway.charge(any()))
                .thenReturn(new PaymentResult(true, "Payment successful", "simulated-transaction"));
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        orderRepository.deleteAll();
        cartRepository.deleteAll();
        userRepository.deleteAll();
        bookRepository.deleteAll();
    }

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
    void registerLoginAndListBooks() throws Exception {
        RegisterRequest request = new RegisterRequest("Alice", "alice@example.com", "password123");

        String registerJson = objectMapper.writeValueAsString(request);
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("alice@example.com"));

        mockMvc.perform(get("/api/v1/books"))
                .andExpect(status().isOk());
    }

    @Test
    void invalidRequestsReturnConsistentValidationErrors() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Valid User", "validation@example.com", "password123"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class).token();

        mockMvc.perform(post("/api/v1/cart/items").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":-1,\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(put("/api/v1/cart/items/{bookId}", 0).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(get("/api/v1/orders/not-a-number").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "x".repeat(256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void validationResponsesIncludeAllFieldAndParameterErrors() throws Exception {
        String registerResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"A\",\"email\":\"invalid\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        var registerErrors = objectMapper.readTree(registerResponse).path("data");
        assertThat(registerErrors.path("username").asText())
                .isEqualTo("Name must be between 2 and 80 characters");
        assertThat(registerErrors.path("email").asText()).isEqualTo("Email should be valid");
        assertThat(registerErrors.path("password").asText())
                .isEqualTo("Password must have at least 6 characters");

        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Valid User", "errors@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String token = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class).token();

        String methodResponse = mockMvc.perform(put("/api/v1/cart/items/{bookId}", 0)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(methodResponse).path("message").asText())
                .isEqualTo("Request validation failed");

        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "x".repeat(256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        String multipleErrors = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        var loginErrors = objectMapper.readTree(multipleErrors).path("data");
        assertThat(loginErrors.path("email").asText()).isEqualTo("Email is required");
        assertThat(loginErrors.path("password").asText()).isEqualTo("Password is required");

        String malformed = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(malformed).path("success").asBoolean()).isFalse();
    }

    @Test
    void malformedBearerTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/cart").header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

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
        when(cardPaymentGateway.charge(any()))
                .thenThrow(new IllegalStateException("sensitive provider details"));

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + auth.token())))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("sensitive provider details");
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void frameworkAndSecurityExceptionsKeepTheirHttpStatuses() throws Exception {
        mockMvc.perform(post("/api/v1/books")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("invalid"))
                .andExpect(status().isUnsupportedMediaType());

        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Security User", "security-error@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Long orderId = createOrderForBook(user, createReservationBook());
        when(cardPaymentGateway.charge(any())).thenThrow(new AccessDeniedException("Denied"));

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + auth.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidBearerTokensReturnSafeJsonOnPublicAndProtectedRoutes() throws Exception {
        var key = Keys.hmacShaKeyFor(Base64.getDecoder().decode(jwtSecret));
        String expired = Jwts.builder().subject("user@example.com")
                .expiration(new Date(System.currentTimeMillis() - 60000))
                .signWith(key).compact();
        String deletedUser = jwtService.generateToken(
                org.springframework.security.core.userdetails.User.withUsername("deleted@example.com")
                        .password("unused").authorities("ROLE_USER").build());
        String noSubject = Jwts.builder().expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(key).compact();

        for (String token : java.util.List.of("invalid-token", "", expired, deletedUser, noSubject)) {
            for (String path : java.util.List.of("/api/v1/cart", "/api/v1/books")) {
                String body = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                        .andExpect(status().isUnauthorized())
                        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                                .contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                        .andExpect(jsonPath("$.timestamp").isNotEmpty())
                        .andExpect(jsonPath("$.success").value(false))
                        .andExpect(jsonPath("$.message").value("Invalid authentication token"))
                        .andReturn().getResponse().getContentAsString();
                assertThat(objectMapper.readTree(body).size()).isEqualTo(4);
                assertThat(body).doesNotContain("Exception", "stackTrace", "deleted@example.com");
                if (!token.isEmpty()) {
                    assertThat(body).doesNotContain(token);
                }
            }
        }
    }

    @Test
    void registrationDetectsDuplicateEmailRegardlessOfCase() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("First User", "same@example.com", "password123"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Second User", "SAME@example.com", "password123"))))
                .andExpect(status().isConflict());
    }

    @Test
    void openApiDescribesBookAndPaymentEndpoints() throws Exception {
        String response = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/books']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items/{bookId}'].put").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items/{bookId}'].delete").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{orderId}'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{orderId}/pay'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andReturn().getResponse().getContentAsString();
        var paths = objectMapper.readTree(response).path("paths");
        assertThat(paths.size()).isEqualTo(9);
        for (String path : List.of("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/books",
                "/api/v1/cart", "/api/v1/cart/items", "/api/v1/cart/items/{bookId}",
                "/api/v1/orders", "/api/v1/orders/{orderId}", "/api/v1/orders/{orderId}/pay")) {
            assertThat(paths.has(path)).as(path).isTrue();
        }
    }

    @Test
    void legacyAndDuplicateRoutesDoNotCreateOrders() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Routes User", "routes@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Book book = createReservationBook();
        cartService.addItem(user.getId(), new AddCartItemRequest(book.getId(), 1));

        for (String path : List.of("/api/auth/login", "/api/books", "/api/cart", "/api/orders",
                "/api/orders/checkout", "/api/v1/orders/checkout")) {
            mockMvc.perform(post(path).header("Authorization", "Bearer " + auth.token()))
                    .andExpect(status().is4xxClientError());
        }
        for (String path : List.of("/api/books", "/api/cart", "/api/orders")) {
            mockMvc.perform(get(path).header("Authorization", "Bearer " + auth.token()))
                    .andExpect(status().is4xxClientError());
        }
        for (String path : List.of("/api/v1/cart", "/api/v1/orders")) {
            int statusCode = mockMvc.perform(get(path)).andReturn().getResponse().getStatus();
            assertThat(statusCode).as(path).isIn(401, 403);
        }
        int paymentStatus = mockMvc.perform(post("/api/v1/orders/1/pay"))
                .andReturn().getResponse().getStatus();
        assertThat(paymentStatus).isIn(401, 403);

        assertThat(orderRepository.count()).isZero();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isEqualTo(1);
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
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + token)
                        .param("paymentMethod", " card "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.paymentStatus").value("PAID"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'PAYMENTS'",
                Integer.class)).isZero();

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.paymentStatus").value("PAID"));
    }

    @Test
    void auditedEntitiesSetAndUpdateTimestamps() throws Exception {
        Book book = bookRepository.saveAndFlush(Book.builder()
                .title("Audited Book")
                .author("Tester")
                .price(new BigDecimal("10.00"))
                .stock(3)
                .active(true)
                .build());
        LocalDateTime createdAt = book.getCreatedAt();
        LocalDateTime originalUpdatedAt = book.getUpdatedAt();
        assertThat(createdAt).isNotNull();
        assertThat(originalUpdatedAt).isNotNull();

        Thread.sleep(2);
        book.setPrice(new BigDecimal("11.00"));
        Book updated = bookRepository.saveAndFlush(book);

        assertThat(updated.getCreatedAt()).isEqualTo(createdAt);
        assertThat(updated.getUpdatedAt()).isAfter(originalUpdatedAt);
    }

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

        when(cardPaymentGateway.charge(any()))
                .thenReturn(new PaymentResult(false, "Payment rejected", null));
        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .header("Authorization", "Bearer " + token)
                        .param("paymentMethod", "CARD"))
                .andExpect(status().isBadRequest());

        Order failedOrder = orderRepository.findById(orderId).orElseThrow();
        assertThat(failedOrder.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(failedOrder.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(2);
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
                .isInstanceOf(BadRequestException.class);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(2);
    }

    @Test
    void scheduledExpirationRestoresStockOnlyForExpiredPendingOrders() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("expiration@example.com", "Expiration User"));
        User pendingUser = userRepository.save(createUser("pending@example.com", "Pending User"));
        User paidUser = userRepository.save(createUser("paid@example.com", "Paid User"));
        Long expiredId = createOrderForBook(user, book);
        Long pendingId = createOrderForBook(pendingUser, book);
        Long paidId = createOrderForBook(paidUser, book);
        paymentService.payForOrder(paidUser.getId(), paidId, "CARD");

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

        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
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
                assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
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
        when(cardPaymentGateway.charge(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            charging.countDown();
            if (!finishCharge.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Payment was not released");
            }
            return new PaymentResult(true, "Payment successful", "simulated-transaction");
        });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> payment = executor.submit(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"));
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
            assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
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

    @Test
    void paymentFailureReleasesReservationAndCannotBeRetried() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("unknown@example.com", "Unknown Payment User"));
        Long orderId = createOrderForBook(user, book);
        when(cardPaymentGateway.charge(any())).thenThrow(new IllegalStateException("Provider timeout"));

        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
                .isInstanceOf(IllegalStateException.class);
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(order.getPaymentStartedAt()).isNotNull();
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
                .isInstanceOf(BadRequestException.class);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        verify(cardPaymentGateway, times(1)).charge(any());
    }

    @Test
    void paymentRejectsAnExistingTransactionBeforeCallingProvider() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("outer-transaction@example.com", "Outer Transaction User"));
        Long orderId = createOrderForBook(user, book);

        transactionTemplate.executeWithoutResult(status -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "CARD"))
                    .isInstanceOf(IllegalTransactionStateException.class);
        });
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PLACED);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        verify(cardPaymentGateway, never()).charge(any());
    }

    private Book createReservationBook() {
        return bookRepository.save(Book.builder()
                .title("Reservation Test")
                .author("Tester")
                .price(new BigDecimal("15.00"))
                .stock(5)
                .active(true)
                .build());
    }

    private Long createOrderForBook(User user, Book book) {
        return transactionTemplate.execute(status -> {
            Cart cart = cartRepository.findByUserId(user.getId()).orElseGet(() -> {
                Cart newCart = new Cart();
                newCart.setUser(user);
                return newCart;
            });
            cart.getItems().add(createCartItem(cart, book, 1));
            cartRepository.save(cart);
            return orderService.createOrder(user.getId(), UUID.randomUUID().toString()).orderId();
        });
    }

    private void setExpiry(Long orderId, LocalDateTime expiresAt) {
        jdbcTemplate.update("UPDATE \"orders\" SET \"expires_at\" = ? WHERE \"id\" = ?", expiresAt, orderId);
    }

    private User createUser(String email, String name) {
        User user = new User();
        user.setEmail(email);
        user.setName(name);
        user.setPassword("encoded-password");
        user.setRole(Role.USER);
        return user;
    }

    private CartItem createCartItem(Cart cart, Book book, int quantity) {
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setBook(book);
        item.setQuantity(quantity);
        return item;
    }
}
