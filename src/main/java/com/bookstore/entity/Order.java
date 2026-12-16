package com.bookstore.entity;

import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.entity.exception.OrderStateException;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "orders")
@Getter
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

    @Column(name = "payment_attempt_id", unique = true)
    private String paymentAttemptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method")
    private PaymentMethod paymentMethod;

    @Column(name = "payment_transaction_id")
    private String paymentTransactionId;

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
        requireState(status == OrderStatus.PLACED && paymentStatus == PaymentStatus.PENDING,
                "Items cannot change after payment starts");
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

    public void startPayment(PaymentMethod method, String attemptId, LocalDateTime startedAt) {
        requireState(status == OrderStatus.PLACED && paymentStatus == PaymentStatus.PENDING,
                "This order is not awaiting payment");
        Objects.requireNonNull(method, "Payment method is required");
        requireText(attemptId, "Payment attempt ID is required");
        Objects.requireNonNull(startedAt, "Payment start time is required");
        this.paymentMethod = method;
        this.paymentAttemptId = attemptId;
        this.paymentStartedAt = startedAt;
        this.paymentStatus = PaymentStatus.IN_PROGRESS;
    }

    public boolean hasUnresolvedPayment() {
        return paymentStatus == PaymentStatus.IN_PROGRESS
                || paymentStatus == PaymentStatus.RECONCILIATION_REQUIRED;
    }

    public void confirmPayment(String transactionId) {
        requireText(transactionId, "Payment transaction ID is required");
        if (paymentStatus == PaymentStatus.PAID && status == OrderStatus.CONFIRMED
                && transactionId.equals(paymentTransactionId)) {
            return;
        }
        requireState(status == OrderStatus.PLACED && hasUnresolvedPayment(),
                "Payment is no longer in progress");
        paymentTransactionId = transactionId;
        paymentStatus = PaymentStatus.PAID;
        status = OrderStatus.CONFIRMED;
    }

    public void requirePaymentReconciliation() {
        requireState(status == OrderStatus.PLACED && hasUnresolvedPayment(),
                "Payment is no longer in progress");
        paymentStatus = PaymentStatus.RECONCILIATION_REQUIRED;
    }

    public void releasePayment(PaymentStatus result) {
        if (result != PaymentStatus.FAILED && result != PaymentStatus.REFUNDED
                && result != PaymentStatus.REFUND_FAILED) {
            throw new IllegalArgumentException("Invalid payment release status: " + result);
        }
        requireState(status == OrderStatus.PLACED && hasUnresolvedPayment(),
                "Payment is no longer in progress");
        paymentStatus = result;
        status = OrderStatus.CANCELLED;
    }

    public void expireReservation(LocalDateTime now, LocalDateTime deadline) {
        Objects.requireNonNull(now, "Current time is required");
        Objects.requireNonNull(deadline, "Reservation deadline is required");
        requireState(status == OrderStatus.PLACED && paymentStatus == PaymentStatus.PENDING
                && !now.isBefore(deadline), "Only overdue pending orders can expire");
        paymentStatus = PaymentStatus.EXPIRED;
        status = OrderStatus.CANCELLED;
    }

    private void requireState(boolean valid, String message) {
        if (!valid) {
            throw new OrderStateException(message);
        }
    }

    private void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    @PrePersist
    public void prePersist() {
        if (status == null) {
            status = DEFAULT_STATUS;
        }
        if (paymentStatus == null) {
            paymentStatus = DEFAULT_PAYMENT_STATUS;
        }
    }

}
