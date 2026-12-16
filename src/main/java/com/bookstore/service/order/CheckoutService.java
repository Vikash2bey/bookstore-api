package com.bookstore.service.order;

import com.bookstore.common.exception.BadRequestException;
import com.bookstore.entity.exception.InsufficientStockException;
import com.bookstore.common.exception.ResourceNotFoundException;
import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.Order;
import com.bookstore.entity.User;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class CheckoutService {

    private final UserRepository userRepository;
    private final CartRepository cartRepository;
    private final BookRepository bookRepository;
    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final OrderReservation orderReservation;

    @Transactional
    public OrderDto checkout(Long userId, String idempotencyKey) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Order existingOrder = findExistingOrder(userId, idempotencyKey);
        if (existingOrder != null) {
            log.debug("Returning existing order {} for user {} after idempotency match",
                    existingOrder.getId(), userId);
            return orderMapper.toDto(existingOrder);
        }

        Cart cart = requireCart(userId);
        Map<Long, Book> lockedBooks = lockBooksForCart(cart);
        Order order = createOrder(user, idempotencyKey, cart, lockedBooks);

        Order savedOrder = orderRepository.save(order);
        cart.getItems().clear();
        cartRepository.save(cart);
        log.info("Created order {} for user {} with {} items",
                savedOrder.getId(), userId, savedOrder.getItems().size());
        return orderMapper.toDto(savedOrder);
    }

    private Order findExistingOrder(Long userId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        return orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey).orElse(null);
    }

    private Cart requireCart(Long userId) {
        Cart cart = cartRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new BadRequestException("Cart is empty"));
        if (cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new BadRequestException("Cart is empty");
        }
        return cart;
    }

    private Map<Long, Book> lockBooksForCart(Cart cart) {
        List<Long> bookIds = cart.getItems().stream()
                .map(item -> item.getBook().getId())
                .distinct()
                .sorted()
                .toList();
        return bookRepository.findAllByIdForUpdate(bookIds).stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));
    }

    private Order createOrder(User user, String idempotencyKey, Cart cart, Map<Long, Book> lockedBooks) {
        Order order = Order.builder()
                .user(user)
                .idempotencyKey(idempotencyKey)
                .expiresAt(orderReservation.newExpiry())
                .build();

        cart.getItems().forEach(item -> {
            Book book = lockedBooks.get(item.getBook().getId());
            if (book == null) {
                throw new ResourceNotFoundException("Book not found: " + item.getBook().getId());
            }
            if (!Boolean.TRUE.equals(book.getActive())) {
                throw new BadRequestException("Book is unavailable");
            }
            if (!book.hasStock(item.getQuantity())) {
                throw new InsufficientStockException("Insufficient stock for book " + book.getTitle()
                        + ". Requested: " + item.getQuantity() + ", Available: " + book.getStock());
            }
            book.reduceStock(item.getQuantity());
            order.addItem(book, item.getQuantity());
        });
        return order;
    }
}
