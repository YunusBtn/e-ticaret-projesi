package com.yunus.job;

import com.yunus.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

// Süresi dolmuş refresh token'ları her gece siler; tablo sonsuza kadar büyümesin.
@Component
@RequiredArgsConstructor
@Slf4j
public class TokenCleanupJob {

    private final RefreshTokenService refreshTokenService;
    private final Clock clock;

    // zone: sunucu UTC'de çalışsa bile Türkiye saatiyle 03:00
    @Scheduled(cron = "${app.token.cleanup-cron}", zone = "Europe/Istanbul")
    @SchedulerLock(name = "token-cleanup", lockAtLeastFor = "1m")
    public void deleteExpiredTokens() {
        int silinen = refreshTokenService.deleteExpired(LocalDateTime.now(clock));
        log.info("Süresi dolmuş refresh token'lar silindi: adet={}", silinen);
    }
}