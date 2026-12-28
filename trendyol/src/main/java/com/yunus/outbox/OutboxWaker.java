package com.yunus.outbox;

import com.yunus.event.OrderEvent;
import com.yunus.job.OutboxRelayJob;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * NE İŞE YARAR? Sipariş kaydedilince outbox'taki mesajın hemen gönderilmesini sağlar: "zil".
 * <p>
 * HANGİ SORUN? Relay düzenli aralıklarla bakıyor; mesaj bir sonraki bakışa kadar boşuna bekliyordu.
 * <p>
 * BAĞLANTILARI: OrderServiceImpl olayı yayınlar -> OutboxWriter satırı yazar -> COMMIT -> bu sınıf -> OutboxRelayJob.
 * <p>
 * Uyandırma kaybolabilir (ör. commit'ten hemen sonra uygulama çöker). Sorun değil: mesaj outbox'ta duruyor,
 * OutboxRelayJob'ın düzenli bakışı onu bulur. Bu sınıf hız içindir, güvence değil.
 */
// Testlerde kapalı (app.scheduling.enabled=false): outbox satırlarını inceleyen testlerin satırını arkadan göndermesin
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class OutboxWaker {

    private final OutboxRelayJob outboxRelayJob;

    // Tek thread + 1 kişilik sıra. Biri çalışırken biri de sırada bekler, fazlası atılır (DiscardPolicy).
    // 500 sipariş aynı anda gelse bile yeter: sıradaki, işe başlayınca o ana kadar biriken HER mesajı alır.
    // Sıra neden 0 değil? Çalışan, tabloya bakıp geçtikten sonra yazılan satırı göremez; onu sıradaki alır
    private final ExecutorService executor = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),
            gorev -> new Thread(gorev, "outbox-waker"),
            new ThreadPoolExecutor.DiscardPolicy());

    // AFTER_COMMIT: commit'ten önce uyandırsaydık relay satırı göremezdi. Rollback olursa bu metot hiç çalışmaz.
    // Bu metot kullanıcının thread'inde çalışır; gönderimi başka thread'e bırakıyoruz ki kullanıcı RabbitMQ'yu beklemesin
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void wakeRelay(OrderEvent event) {
        executor.execute(this::publishQuietly);
    }

    private void publishQuietly() {
        try {
            outboxRelayJob.publishPending();
        } catch (RuntimeException e) {
            // Yakalamazsak hata log'umuza değil konsola düşer. Mesaj outbox'ta, düzenli bakışta yeniden denenecek
            log.warn("Outbox uyandırması başarısız, düzenli bakış tekrar deneyecek: {}", e.toString());
        }
    }

    // Uygulama kapanırken yarıdaki gönderim bitsin diye en fazla 5 saniye bekle
    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}