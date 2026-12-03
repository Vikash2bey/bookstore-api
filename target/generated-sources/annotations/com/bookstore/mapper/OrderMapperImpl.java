package com.bookstore.mapper;

import com.bookstore.dto.OrderDto;
import com.bookstore.dto.OrderItemDto;
import com.bookstore.entity.Book;
import com.bookstore.entity.Order;
import com.bookstore.entity.OrderItem;
import com.bookstore.entity.User;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.processing.Generated;
import org.springframework.stereotype.Component;

@Generated(
    value = "org.mapstruct.ap.MappingProcessor",
    date = "2026-12-03T12:51:09+0530",
    comments = "version: 1.6.3, compiler: javac, environment: Java 21.0.9 (Oracle Corporation)"
)
@Component
public class OrderMapperImpl implements OrderMapper {

    @Override
    public OrderDto toDto(Order order) {
        if ( order == null ) {
            return null;
        }

        OrderDto.OrderDtoBuilder orderDto = OrderDto.builder();

        orderDto.orderId( order.getId() );
        orderDto.userId( orderUserId( order ) );
        orderDto.items( orderItemListToOrderItemDtoList( order.getItems() ) );
        if ( order.getStatus() != null ) {
            orderDto.status( order.getStatus().name() );
        }
        orderDto.totalAmount( order.getTotalAmount() );
        orderDto.createdAt( order.getCreatedAt() );
        orderDto.expiresAt( order.getExpiresAt() );

        return orderDto.build();
    }

    @Override
    public OrderItemDto toDto(OrderItem item) {
        if ( item == null ) {
            return null;
        }

        OrderItemDto.OrderItemDtoBuilder orderItemDto = OrderItemDto.builder();

        orderItemDto.bookId( itemBookId( item ) );
        orderItemDto.title( itemBookTitle( item ) );
        orderItemDto.quantity( item.getQuantity() );
        orderItemDto.unitPrice( item.getUnitPrice() );
        orderItemDto.lineTotal( item.getLineTotal() );

        return orderItemDto.build();
    }

    private Long orderUserId(Order order) {
        User user = order.getUser();
        if ( user == null ) {
            return null;
        }
        return user.getId();
    }

    protected List<OrderItemDto> orderItemListToOrderItemDtoList(List<OrderItem> list) {
        if ( list == null ) {
            return null;
        }

        List<OrderItemDto> list1 = new ArrayList<OrderItemDto>( list.size() );
        for ( OrderItem orderItem : list ) {
            list1.add( toDto( orderItem ) );
        }

        return list1;
    }

    private Long itemBookId(OrderItem orderItem) {
        Book book = orderItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getId();
    }

    private String itemBookTitle(OrderItem orderItem) {
        Book book = orderItem.getBook();
        if ( book == null ) {
            return null;
        }
        return book.getTitle();
    }
}
