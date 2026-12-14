package com.bookstore.entity;

import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "orders")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order extends AuditedEntity {

    private static final OrderStatus DEFAULT_STATUS = OrderStatus.PLACED;
    private static final PaymentStatus DEFAULT_PAYMENT_STATUS = PaymentStatus.PENDING;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private OrderStatus status = DEFAULT_STATUS;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false)
    @Builder.Default
    private PaymentStatus paymentStatus = DEFAULT_PAYMENT_STATUS;

    @Column(nullable = false, precision = 19, scale = 2)
    @Builder.Default
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(name = "expires_at", updatable = false)
    private LocalDateTime expiresAt;

    @Column(name = "payment_started_at")
    private LocalDateTime paymentStartedAt;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    public Order(User user, String idempotencyKey, LocalDateTime expiresAt) {
        this.user = Objects.requireNonNull(user, "user is required");
        this.idempotencyKey = idempotencyKey;
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiry is required");
        this.status = DEFAULT_STATUS;
        this.paymentStatus = DEFAULT_PAYMENT_STATUS;
        this.totalAmount = BigDecimal.ZERO;
        this.items = new ArrayList<>();
    }

    public void addItem(Book book, int quantity) {
        Objects.requireNonNull(book, "book is required");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        OrderItem item = OrderItem.builder()
                .order(this)
                .book(book)
                .bookTitle(Objects.requireNonNull(book.getTitle(), "book title is required"))
                .bookAuthor(Objects.requireNonNull(book.getAuthor(), "book author is required"))
                .quantity(quantity)
                .unitPrice(Objects.requireNonNull(book.getPrice(), "book price is required"))
                .build();
        items.add(item);
        totalAmount = totalAmount.add(item.getLineTotal());
    }

    @jakarta.persistence.PrePersist
    public void prePersist() {
        if (status == null) {
            status = DEFAULT_STATUS;
        }
        if (paymentStatus == null) {
            paymentStatus = DEFAULT_PAYMENT_STATUS;
        }
    }

}
