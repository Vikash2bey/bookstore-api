package com.bookstore.dto;

import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
@Builder
public record OrderDto(
        Long orderId,
        Long userId,
        OrderStatus status,
        PaymentStatus paymentStatus,
        BigDecimal totalAmount,
        LocalDateTime createdAt,
        LocalDateTime expiresAt,
        List<OrderItemDto> items
) {}
