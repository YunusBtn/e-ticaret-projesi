package com.yunus.repository;

import com.yunus.entity.Order;
import com.yunus.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @EntityGraph(attributePaths = "user")
    Page<Order> findByUserId(Long userId, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "user")
    Page<Order> findAll(Pageable pageable);

    boolean existsByUserIdAndStatusIn(Long userId, Collection<OrderStatus> statuses);

    @Query("select o.id from Order o "
            + "where o.status = com.yunus.enums.OrderStatus.PENDING and o.createdAt < :sinir "
            + "order by o.createdAt")
    List<Long> findExpiredPendingIds(@Param("sinir") LocalDateTime sinir, Pageable pageable);

}
