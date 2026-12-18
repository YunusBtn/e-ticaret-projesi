package com.yunus.repository;

import com.yunus.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    long countByUserIdAndIsReadFalse(Long userId);

    // Tek DELETE. @Query olmasaydı Spring Data kayıtları önce çeker, sonra tek tek silerdi (N+1)
    @Modifying
    @Query("delete from Notification n where n.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    Page<Notification> findByUserId(Long userId, Pageable pageable);
}