package com.yunus.job;

import com.yunus.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

// 24 saatten eski Idempotency-Key kayıtlarını her gece siler.
@Component
@RequiredArgsConstructor
@Slf4j
public class IdempotencyCleanupJob {

    private static final Duration SAKLAMA_SURESI = Duration.ofHours(24);

    private final IdempotencyService idempotencyService;
    private final Clock clock;

    @Scheduled(cron = "0 30 3 * * *", zone = "Europe/Istanbul")
    @SchedulerLock(name = "idempotency-cleanup", lockAtLeastFor = "1m")
    public void deleteOldKeys() {
        int silinen = idempotencyService.deleteOlderThan(LocalDateTime.now(clock).minus(SAKLAMA_SURESI));
        log.info("Eski Idempotency-Key kayıtları silindi: adet={}", silinen);
    }
}