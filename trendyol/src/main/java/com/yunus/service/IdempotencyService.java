package com.yunus.service;

import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.IdempotencyKey;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.repository.IdempotencyKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final int MAX_KEY_LENGTH = 100;

    private final IdempotencyKeyRepository idempotencyKeyRepository;

    /**
     * Anahtarı sahiplenmeye çalışır.
     * Boş dönerse istek ilk kez geliyor, sipariş oluşturulmalı.
     * Dolu dönerse istek tekrar: içindeki, daha önce oluşan siparişin id'si.
     */
    // MANDATORY: siparişle aynı transaction'da çalışmak zorunda; transaction yoksa hata verir
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> claim(Long userId, String key, OrderRequest request) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw new BusinessException(ErrorType.VALIDATION_ERROR,
                    "Idempotency-Key 1-" + MAX_KEY_LENGTH + " karakter olmalıdır");
        }

        String ozet = hash(request);
        if (idempotencyKeyRepository.insertIfAbsent(userId, key, ozet) == 1) {
            return Optional.empty();
        }

        IdempotencyKey onceki = find(userId, key);
        if (!onceki.getRequestHash().equals(ozet)) {
            throw new BusinessException(ErrorType.IDEMPOTENCY_KEY_REUSED);
        }
        return Optional.of(onceki.getOrderId());
    }

    /** Anahtarı, oluşan siparişe bağlar. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(Long userId, String key, Long orderId) {
        find(userId, key).setOrderId(orderId);   // dirty checking: commit anında UPDATE gider
    }

    /** Verilen zamandan eski anahtarları siler, silinen satır sayısını döner. */
    @Transactional
    public int deleteOlderThan(LocalDateTime sinir) {
        return idempotencyKeyRepository.deleteOlderThan(sinir);
    }

    private IdempotencyKey find(Long userId, String key) {
        return idempotencyKeyRepository.findByUserIdAndIdempotencyKey(userId, key)
                .orElseThrow(() -> new BusinessException(ErrorType.CONCURRENT_UPDATE));
    }

    // OrderRequest'e yeni alan eklenirse buraya da eklenmeli
    private static String hash(OrderRequest request) {
        String icerik = request.getItems().stream()
                .map(kalem -> kalem.getProductId() + "x" + kalem.getQuantity())
                .collect(Collectors.joining(","));
        try {
            byte[] ozet = MessageDigest.getInstance("SHA-256").digest(icerik.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(ozet);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 desteklenmiyor", e);
        }
    }
}