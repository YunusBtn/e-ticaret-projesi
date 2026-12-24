package com.yunus.event;

import java.math.BigDecimal;

public sealed interface OrderEvent {

    String CREATED = "order.created";
    String PAID = "order.paid";
    String CANCELLED = "order.cancelled";
    String SHIPPED = "order.shipped";
    String DELIVERED = "order.delivered";

    Long orderId();

    Long userId();

    record Created(Long orderId, Long userId, BigDecimal totalPrice) implements OrderEvent {
    }

    record Paid(Long orderId, Long userId, BigDecimal totalPrice) implements OrderEvent {
    }

    record Cancelled(Long orderId, Long userId, CancelReason reason) implements OrderEvent {
    }

    record Shipped(Long orderId, Long userId) implements OrderEvent {
    }

    record Delivered(Long orderId, Long userId) implements OrderEvent {
    }

    enum CancelReason {
        CUSTOMER, TIMEOUT
    }

    static String typeOf(OrderEvent event) {
        return switch (event) {
            case Created c -> CREATED;
            case Paid p -> PAID;
            case Cancelled c -> CANCELLED;
            case Shipped s -> SHIPPED;
            case Delivered d -> DELIVERED;
        };
    }
}