package com.bookstore.service;

import com.bookstore.dto.BookDto;
import com.bookstore.entity.Book;
import com.bookstore.mapper.BookMapper;
import com.bookstore.repository.BookRepository;
import com.bookstore.service.impl.BookServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookServiceImplTest {

    @Test
    void forwardsPagingAndSortingToRepositoryAndPreservesMetadata() {
        BookRepository books = mock(BookRepository.class);
        BookMapper mapper = mock(BookMapper.class);
        Book book = new Book();
        BookDto dto = mock(BookDto.class);
        var pageable = PageRequest.of(1, 2, Sort.by("title"));
        when(books.findByActiveTrue(pageable)).thenReturn(new PageImpl<>(List.of(book), pageable, 3));
        when(mapper.toDto(book)).thenReturn(dto);

        var result = new BookServiceImpl(books, mapper).getAllBooks(pageable);

        assertThat(result.getContent()).containsExactly(dto);
        assertThat(result.getTotalElements()).isEqualTo(3);
        assertThat(result.getTotalPages()).isEqualTo(2);
        assertThat(result.getNumber()).isEqualTo(1);
        verify(books).findByActiveTrue(pageable);
    }
}
