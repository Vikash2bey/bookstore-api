package com.bookstore.entity;

import com.bookstore.entity.exception.InsufficientStockException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookTest {

    @Test
    void reducingStockRejectsInsufficientInventoryWithoutChangingIt() {
        Book book = Book.builder().title("Book").stock(1).build();

        assertThatThrownBy(() -> book.reduceStock(2))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessage("Not enough stock for book: Book");
        assertThat(book.getStock()).isEqualTo(1);
    }

    @Test
    void reducingStockDeductsAvailableInventory() {
        Book book = Book.builder().title("Book").stock(3).build();

        book.reduceStock(2);

        assertThat(book.getStock()).isEqualTo(1);
    }
}
