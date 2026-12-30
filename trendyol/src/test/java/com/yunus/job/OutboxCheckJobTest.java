package com.yunus.job;

import com.yunus.repository.OutboxRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
@DisplayName("OutboxCheckJob")
class OutboxCheckJobTest {

    @Mock OutboxRepository outboxRepository;

    @Test
    @DisplayName("5 dakikadan uzun bekleyen mesaj varsa uyarır, yoksa susar")
    void sadeceBekleyenVarsaUyarir(CapturedOutput log) {
        // Saat 10:00'da donduruldu → sınır 09:55 olmalı
        Clock saat = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
        OutboxCheckJob job = new OutboxCheckJob(outboxRepository, saat, Duration.ofMinutes(5));
        LocalDateTime sinir = LocalDateTime.of(2026, 12, 28, 9, 55);
        when(outboxRepository.countUnpublishedBefore(sinir)).thenReturn(0, 3);
        when(outboxRepository.countUnpublishedToKafkaBefore(sinir)).thenReturn(0, 7);

        job.warnIfStuck();
        assertThat(log.getOut()).doesNotContain("Outbox'ta");

        job.warnIfStuck();
        assertThat(log.getOut())
                .contains("Outbox'ta 3 mesaj 5 dakikadan uzun süredir RabbitMQ tarafına gönderilemedi")
                .contains("Outbox'ta 7 mesaj 5 dakikadan uzun süredir Kafka tarafına gönderilemedi");
    }
}