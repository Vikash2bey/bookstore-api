package com.bookstore.controller;

import com.bookstore.common.constants.ApiConstant;
import com.bookstore.dto.BookDto;
import com.bookstore.common.response.ApiResponse;
import com.bookstore.service.BookService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;

@RestController
@RequestMapping(ApiConstant.BOOKS)
@RequiredArgsConstructor
public class BookController {

    private final BookService bookService;

    @GetMapping
    public ApiResponse<PagedModel<BookDto>> getBooks(
            @ParameterObject @PageableDefault(size = 20, sort = {"title", "id"}) Pageable pageable) {
        return ApiResponse.success("Books retrieved successfully", new PagedModel<>(bookService.getAllBooks(pageable)));
    }
}
