package com.bookstore.mapper;

import com.bookstore.dto.BookDto;
import com.bookstore.entity.Book;
import javax.annotation.processing.Generated;
import org.springframework.stereotype.Component;

@Generated(
    value = "org.mapstruct.ap.MappingProcessor",
    date = "2026-12-03T12:51:08+0530",
    comments = "version: 1.6.3, compiler: javac, environment: Java 21.0.9 (Oracle Corporation)"
)
@Component
public class BookMapperImpl implements BookMapper {

    @Override
    public BookDto toDto(Book book) {
        if ( book == null ) {
            return null;
        }

        BookDto.BookDtoBuilder bookDto = BookDto.builder();

        bookDto.active( book.getActive() );
        bookDto.id( book.getId() );
        bookDto.title( book.getTitle() );
        bookDto.author( book.getAuthor() );
        bookDto.price( book.getPrice() );
        bookDto.stock( book.getStock() );

        return bookDto.build();
    }
}
