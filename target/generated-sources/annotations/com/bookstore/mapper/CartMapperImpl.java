package com.bookstore.mapper;

import com.bookstore.dto.CartDto;
import com.bookstore.dto.CartItemDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.entity.User;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.processing.Generated;
import org.springframework.stereotype.Component;

@Generated(
    value = "org.mapstruct.ap.MappingProcessor",
    date = "2026-12-03T12:51:08+0530",
    comments = "version: 1.6.3, compiler: javac, environment: Java 21.0.9 (Oracle Corporation)"
)
@Component
public class CartMapperImpl implements CartMapper {

    @Override
    public CartDto toDto(Cart cart) {
        if ( cart == null ) {
            return null;
        }

        CartDto.CartDtoBuilder cartDto = CartDto.builder();

        cartDto.cartId( cart.getId() );
        cartDto.userId( cartUserId( cart ) );
        cartDto.items( cartItemListToCartItemDtoList( cart.getItems() ) );

        cartDto.totalAmount( calculateTotal(cart) );

        return cartDto.build();
    }

    @Override
    public CartItemDto toDto(CartItem item) {
        if ( item == null ) {
            return null;
        }

        CartItemDto.CartItemDtoBuilder cartItemDto = CartItemDto.builder();

        cartItemDto.bookId( itemBookId( item ) );
        cartItemDto.title( itemBookTitle( item ) );
        cartItemDto.author( itemBookAuthor( item ) );
        cartItemDto.unitPrice( itemBookPrice( item ) );
        cartItemDto.quantity( item.getQuantity() );

        cartItemDto.lineTotal( item.getBook().getPrice().multiply(java.math.BigDecimal.valueOf(item.getQuantity())) );

        return cartItemDto.build();
    }

    private Long cartUserId(Cart cart) {
        User user = cart.getUser();
        if ( user == null ) {
            return null;
        }
        return user.getId();
    }

    protected List<CartItemDto> cartItemListToCartItemDtoList(List<CartItem> list) {
        if ( list == null ) {
            return null;
        }

        List<CartItemDto> list1 = new ArrayList<CartItemDto>( list.size() );
        for ( CartItem cartItem : list ) {
            list1.add( toDto( cartItem ) );
        }

        return list1;
    }

    private Long itemBookId(CartItem cartItem) {
        Book book = cartItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getId();
    }

    private String itemBookTitle(CartItem cartItem) {
        Book book = cartItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getTitle();
    }

    private String itemBookAuthor(CartItem cartItem) {
        Book book = cartItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getAuthor();
    }

    private BigDecimal itemBookPrice(CartItem cartItem) {
        Book book = cartItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getPrice();
    }
}
