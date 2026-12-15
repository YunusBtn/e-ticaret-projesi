package com.yunus.dto.product;


import java.math.BigDecimal;
import java.time.LocalDateTime;


public record ProductResponse(
        Long id,
        String name,
        String description,
        BigDecimal price,
        Integer stockQuantity,
        Long version,
        LocalDateTime createdAt
) {


}
