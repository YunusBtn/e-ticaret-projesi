package com.yunus.repository;

import com.yunus.entity.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    // 1 dönerse anahtar ilk kez geldi, 0 dönerse zaten vardı.
    // Aynı anahtarla eşzamanlı gelen ikinci istek, birincinin transaction'ı bitene kadar burada bekler.
    @Modifying
    @Query(value = """
            insert into trendyol.idempotency_keys (user_id, idempotency_key, request_hash)
            values (:userId, :anahtar, :ozet)
            on conflict (user_id, idempotency_key) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("userId") Long userId,
                       @Param("anahtar") String anahtar,
                       @Param("ozet") String ozet);

    @Modifying
    @Query("delete from IdempotencyKey k where k.createdAt < :sinir")
    int deleteOlderThan(@Param("sinir") LocalDateTime sinir);
}