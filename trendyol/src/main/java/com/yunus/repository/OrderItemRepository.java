package com.yunus.repository;

import com.yunus.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {
Optional<OrderItem> findByid(Long id);

}
