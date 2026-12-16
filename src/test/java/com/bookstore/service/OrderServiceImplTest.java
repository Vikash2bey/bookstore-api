package com.bookstore.service;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Order;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.impl.OrderServiceImpl;
import com.bookstore.service.order.CheckoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.List;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock private OrderRepository orders;
    @Mock private OrderMapper mapper;
    @Mock private CheckoutService checkoutService;
    private OrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new OrderServiceImpl(orders, mapper, checkoutService);
    }

    @Test
    void delegatesOrderCreationToCheckoutService() {
        OrderDto result = mock(OrderDto.class);
        when(checkoutService.checkout(7L, "request-key")).thenReturn(result);

        assertThat(service.createOrder(7L, "request-key")).isSameAs(result);
        verify(checkoutService).checkout(7L, "request-key");
    }

    @Test
    void retrievesOrderForTheRequestedUser() {
        Order order = new Order();
        OrderDto result = mock(OrderDto.class);
        when(orders.findByIdAndUserId(12L, 7L)).thenReturn(Optional.of(order));
        when(mapper.toDto(order)).thenReturn(result);

        assertThat(service.getOrder(7L, 12L)).isSameAs(result);
        verify(orders).findByIdAndUserId(12L, 7L);
    }

    @Test
    void forwardsUserAndPagingToRepositoryAndPreservesMetadata() {
        Order order = new Order();
        OrderDto dto = mock(OrderDto.class);
        var pageable = PageRequest.of(1, 2, Sort.by("createdAt").descending());
        when(orders.findByUserId(7L, pageable)).thenReturn(new PageImpl<>(List.of(order), pageable, 3));
        when(mapper.toDto(order)).thenReturn(dto);

        var result = service.getOrdersForUser(7L, pageable);

        assertThat(result.getContent()).containsExactly(dto);
        assertThat(result.getTotalElements()).isEqualTo(3);
        assertThat(result.getTotalPages()).isEqualTo(2);
        assertThat(result.getNumber()).isEqualTo(1);
        verify(orders).findByUserId(7L, pageable);
    }
}
