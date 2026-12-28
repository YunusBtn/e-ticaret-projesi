package com.yunus.job;

import com.yunus.repository.OutboxRepository;
import com.yunus.repository.ProcessedMessageRepository;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * NE İŞE YARAR? İşi biten mesaj kayıtlarını her gece siler.
 * <p>
 * HANGİ SORUN? Her sipariş olayı outbox_events'te ve processed_messages'ta birer satır bırakıyor; tablolar sonsuza kadar büyürdü.
 * <p>
 * BAĞLANTILARI: OutboxRepository (gönderilmiş mesajlar) ve ProcessedMessageRepository (işlenen mesajlar defteri).
 */
@Component
@Slf4j
public class MessageCleanupJob {

    private final OutboxRepository outboxRepository;
    private final ProcessedMessageRepository processedMessageRepository;
    private final Clock clock;
    private final Duration outboxRetention;
    private final Duration processedRetention;

    public MessageCleanupJob(OutboxRepository outboxRepository,
                             ProcessedMessageRepository processedMessageRepository,
                             Clock clock,
                             @Value("${app.messaging.outbox-retention}") Duration outboxRetention,
                             @Value("${app.messaging.processed-retention}") Duration processedRetention) {
        this.outboxRepository = outboxRepository;
        this.processedMessageRepository = processedMessageRepository;
        this.clock = clock;
        this.outboxRetention = outboxRetention;
        this.processedRetention = processedRetention;
    }

    // lockAtLeastFor: iş milisaniyeler sürüyor. Saati biraz geride olan kopya, kilit açıldıktan sonra
    //   aynı işi tekrar başlatmasın diye kilit en az 1 dakika dolu kalır
    @Scheduled(cron = "${app.messaging.cleanup-cron}", zone = "Europe/Istanbul")
    @SchedulerLock(name = "message-cleanup", lockAtLeastFor = "1m")
    public void deleteOldMessages() {
        LocalDateTime simdi = LocalDateTime.now(clock);

        int gonderilen = outboxRepository.deletePublishedBefore(simdi.minus(outboxRetention));
        int islenen = processedMessageRepository.deleteProcessedBefore(simdi.minus(processedRetention));

        log.info("Eski mesaj kayıtları silindi: outbox={}, processed={}", gonderilen, islenen);
    }
}