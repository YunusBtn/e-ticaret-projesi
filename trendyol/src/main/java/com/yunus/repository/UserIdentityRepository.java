package com.yunus.repository;

import com.yunus.entity.UserIdentity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, Long> {

    @EntityGraph(attributePaths = "user")
    Optional<UserIdentity> findByIssuerAndSubject(String issuer, String subject);

    // Tek DELETE (bkz. NotificationRepository.deleteByUserId)
    @Modifying
    @Query("delete from UserIdentity i where i.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}