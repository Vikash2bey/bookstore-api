package com.bookstore;

import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.common.constants.Role;
import com.bookstore.entity.User;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.OrderService;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.PaymentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.security.jwt.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.orders.reservation-duration=PT2M",
        "app.orders.expiration-check-interval=PT1H",
        "app.payments.reconciliation-check-interval=PT1H"
})
@ActiveProfiles("dev")
abstract class IntegrationTestSupport {

    @Autowired
    WebApplicationContext context;

    MockMvc mockMvc;

    final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    UserRepository userRepository;

    @Autowired
    BookRepository bookRepository;

    @Autowired
    CartRepository cartRepository;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    OrderService orderService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @MockitoBean
    CardPaymentGateway cardPaymentGateway;

    @BeforeEach
    void setUp() {
        when(cardPaymentGateway.charge(any(), any(), any()))
                .thenReturn(new PaymentResult(true, "Payment successful", "simulated-transaction"));
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        orderRepository.deleteAll();
        cartRepository.deleteAll();
        userRepository.deleteAll();
        bookRepository.deleteAll();
    }

    Book createReservationBook() {
        return bookRepository.save(Book.builder()
                .title("Reservation Test")
                .author("Tester")
                .price(new BigDecimal("15.00"))
                .stock(5)
                .active(true)
                .build());
    }

    Long createOrderForBook(User user, Book book) {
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

    void setExpiry(Long orderId, LocalDateTime expiresAt) {
        jdbcTemplate.update("UPDATE \"orders\" SET \"expires_at\" = ? WHERE \"id\" = ?", expiresAt, orderId);
    }

    User createUser(String email, String name) {
        User user = new User();
        user.setEmail(email);
        user.setName(name);
        user.setPassword("encoded-password");
        user.setRole(Role.USER);
        return user;
    }

    CartItem createCartItem(Cart cart, Book book, int quantity) {
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setBook(book);
        item.setQuantity(quantity);
        return item;
    }
}
