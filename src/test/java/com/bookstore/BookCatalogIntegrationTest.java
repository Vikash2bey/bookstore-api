package com.bookstore;

import com.bookstore.entity.Book;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BookCatalogIntegrationTest extends IntegrationTestSupport {

    @Test
    void bookListPagesActiveBooksWithDefaultsSortingAndMetadata() throws Exception {
        for (int i = 0; i < 23; i++) {
            bookRepository.save(Book.builder().title(String.format("Book %02d", i)).author("Tester")
                    .price(BigDecimal.TEN).stock(1).active(true).build());
        }
        bookRepository.save(Book.builder().title("Hidden").author("Tester")
                .price(BigDecimal.TEN).stock(1).active(false).build());

        mockMvc.perform(get("/api/v1/books"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(20))
                .andExpect(jsonPath("$.data.content[0].title").value("Book 00"))
                .andExpect(jsonPath("$.data.page.size").value(20))
                .andExpect(jsonPath("$.data.page.number").value(0))
                .andExpect(jsonPath("$.data.page.totalElements").value(23))
                .andExpect(jsonPath("$.data.page.totalPages").value(2));
        mockMvc.perform(get("/api/v1/books").param("page", "1").param("size", "2")
                        .param("sort", "title,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].title").value("Book 20"))
                .andExpect(jsonPath("$.data.content[1].title").value("Book 19"))
                .andExpect(jsonPath("$.data.page.number").value(1))
                .andExpect(jsonPath("$.data.page.totalElements").value(23))
                .andExpect(jsonPath("$.data.page.totalPages").value(12));
        mockMvc.perform(get("/api/v1/books").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.page.totalElements").value(23));
        mockMvc.perform(get("/api/v1/books").param("size", "2147483647"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page.size").value(2000));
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
}
