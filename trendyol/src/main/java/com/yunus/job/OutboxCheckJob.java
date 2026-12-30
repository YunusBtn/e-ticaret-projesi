package com.yunus.job;

import com.yunus.repository.OutboxRepository;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * NE İŞE YARAR? Outbox'ta uzun süredir gönderilemeyen mesaj var mı diye bakar, varsa ERROR log'u yazar.
 * <p>
 * HANGİ SORUN? RabbitMQ ya da Kafka kapalıysa siparişler alınmaya devam eder, mesajlar outbox'ta birikir. Kimse fark
 * etmezse müşteriler saatlerce bildirim alamaz, raporlar eksik kalır.
 * <p>
 * BAĞLANTILARI: OutboxRelay ve KafkaOutboxRelay gönderir; bu sınıf onların yetişip yetişmediğine bakar.
 * DeadLetterCheckJob'ın gönderen taraftaki eşi.
 */
@Component
@Slf4j
public class OutboxCheckJob {

    private final OutboxRepository outboxRepository;
    private final Clock clock;
    private final Duration stuckAfter;

    public OutboxCheckJob(OutboxRepository outboxRepository,
                          Clock clock,
                          @Value("${app.outbox.stuck-after}") Duration stuckAfter) {
        this.outboxRepository = outboxRepository;
        this.clock = clock;
        this.stuckAfter = stuckAfter;
    }

    // lockAtLeastFor = çalışma aralığı: iki kopya farklı dakikalarda baksa bile aynı uyarı iki kez yazılmaz
    @Scheduled(fixedDelayString = "${app.outbox.check-interval}")
    @SchedulerLock(name = "outbox-check", lockAtLeastFor = "${app.outbox.check-interval}")
    public void warnIfStuck() {
        LocalDateTime sinir = LocalDateTime.now(clock).minus(stuckAfter);
        warnIfAny("RabbitMQ", outboxRepository.countUnpublishedBefore(sinir));
        warnIfAny("Kafka", outboxRepository.countUnpublishedToKafkaBefore(sinir));
    }

    private void warnIfAny(String hedef, int bekleyen) {
        if (bekleyen > 0) {
            log.error("Outbox'ta {} mesaj {} dakikadan uzun süredir {} tarafına gönderilemedi. {} çalışıyor mu?",
                    bekleyen, stuckAfter.toMinutes(), hedef, hedef);
        }
    }
}