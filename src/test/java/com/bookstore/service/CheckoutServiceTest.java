package com.bookstore.service;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.entity.Order;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.entity.exception.InsufficientStockException;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.order.CheckoutService;
import com.bookstore.service.order.OrderReservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CheckoutServiceTest {

    @Mock private UserRepository users;
    @Mock private CartRepository carts;
    @Mock private BookRepository books;
    @Mock private OrderRepository orders;
    @Mock private OrderMapper mapper;
    @Mock private OrderReservation reservation;
    private CheckoutService service;

    @BeforeEach
    void setUp() {
        service = new CheckoutService(users, carts, books, orders, mapper, reservation);
    }

    @Test
    void existingIdempotencyKeyReturnsExistingOrderWithoutReservingStock() {
        Order existing = new Order();
        User user = new User();
        OrderDto dto = mock(OrderDto.class);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(user));
        when(orders.findByUserIdAndIdempotencyKey(1L, "key")).thenReturn(Optional.of(existing));
        when(mapper.toDto(existing)).thenReturn(dto);

        assertThat(service.checkout(1L, "key")).isSameAs(dto);
        verifyNoInteractions(books, carts, reservation);
    }

    @Test
    void emptyCartCannotBeSubmitted() {
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(new User()));
        when(carts.findByUserIdForUpdate(1L)).thenReturn(Optional.of(new Cart()));

        assertThatThrownBy(() -> service.checkout(1L, null)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(books, reservation);
    }

    @Test
    void insufficientStockDoesNotCreateOrder() {
        Book book = new Book();
        book.setId(3L);
        book.setStock(1);
        book.setTitle("Book");
        book.setActive(true);
        CartItem item = new CartItem();
        item.setBook(book);
        item.setQuantity(2);
        Cart cart = new Cart();
        cart.getItems().add(item);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(new User()));
        when(carts.findByUserIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(books.findAllByIdForUpdate(List.of(3L))).thenReturn(List.of(book));
        when(reservation.newExpiry()).thenReturn(java.time.LocalDateTime.now().plusMinutes(15));

        assertThatThrownBy(() -> service.checkout(1L, null)).isInstanceOf(InsufficientStockException.class);
        assertThat(book.getStock()).isEqualTo(1);
        verify(orders, never()).save(any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void unavailableLockedBookCannotBePurchasedDespiteActiveCartReference(Boolean active) {
        Book cartBook = Book.builder().id(3L).active(true).stock(5).build();
        Book lockedBook = Book.builder().id(3L).active(active).stock(5).build();
        CartItem item = CartItem.builder().book(cartBook).quantity(2).build();
        Cart cart = new Cart();
        cart.getItems().add(item);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(new User()));
        when(carts.findByUserIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(books.findAllByIdForUpdate(List.of(3L))).thenReturn(List.of(lockedBook));
        when(reservation.newExpiry()).thenReturn(java.time.LocalDateTime.now().plusMinutes(15));

        assertThatThrownBy(() -> service.checkout(1L, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Book is unavailable");

        assertThat(lockedBook.getStock()).isEqualTo(5);
        assertThat(cartBook.getStock()).isEqualTo(5);
        assertThat(cart.getItems()).containsExactly(item);
        verify(orders, never()).save(any());
        verify(carts, never()).save(any());
        verifyNoInteractions(mapper);
    }

    @Test
    void successfulCheckoutReservesStockCreatesOrderAndEmptiesCart() {
        Book book = Book.builder()
                .id(3L)
                .title("Book")
                .author("Author")
                .price(new BigDecimal("12.00"))
                .stock(3)
                .active(true)
                .build();
        CartItem item = CartItem.builder().book(book).quantity(2).build();
        Cart cart = Cart.builder().items(new java.util.ArrayList<>(List.of(item))).build();
        User user = new User();
        OrderDto result = mock(OrderDto.class);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(user));
        when(carts.findByUserIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(books.findAllByIdForUpdate(List.of(3L))).thenReturn(List.of(book));
        when(reservation.newExpiry()).thenReturn(java.time.LocalDateTime.now().plusMinutes(15));
        when(orders.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toDto(any(Order.class))).thenReturn(result);

        assertThat(service.checkout(1L, null)).isSameAs(result);

        assertThat(book.getStock()).isEqualTo(1);
        assertThat(cart.getItems()).isEmpty();
        verify(orders).save(any(Order.class));
        verify(carts).save(cart);
    }

    @Test
    void locksUserAndCartBeforeBooksInIdOrder() {
        Book first = Book.builder().id(1L).title("First").author("Author").price(BigDecimal.TEN).stock(2).active(true).build();
        Book second = Book.builder().id(2L).title("Second").author("Author").price(BigDecimal.TEN).stock(2).active(true).build();
        Cart cart = Cart.builder().items(new java.util.ArrayList<>(List.of(
                CartItem.builder().book(second).quantity(1).build(),
                CartItem.builder().book(first).quantity(1).build()))).build();
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(new User()));
        when(carts.findByUserIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(books.findAllByIdForUpdate(List.of(1L, 2L))).thenReturn(List.of(first, second));
        when(reservation.newExpiry()).thenReturn(java.time.LocalDateTime.now().plusMinutes(15));
        when(orders.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.checkout(1L, null);

        InOrder locks = inOrder(users, carts, books);
        locks.verify(users).findByIdForUpdate(1L);
        locks.verify(carts).findByUserIdForUpdate(1L);
        locks.verify(books).findAllByIdForUpdate(List.of(1L, 2L));
    }
}
