package com.bookstore.service;

import com.bookstore.dto.BookDto;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BookService {
    Page<BookDto> getAllBooks(Pageable pageable);
}
