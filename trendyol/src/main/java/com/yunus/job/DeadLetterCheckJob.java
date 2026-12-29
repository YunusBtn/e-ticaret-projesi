package com.yunus.job;

import com.yunus.config.RabbitMqConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * NE İŞE YARAR? DLQ'larda (işlenemeyen mesajların kuyrukları) mesaj var mı diye düzenli bakar, varsa ERROR log'u yazar.
 * <p>
 * HANGİ SORUN? DLQ'ya kimse bakmazsa oradaki mesaj kaybolmuş sayılır: müşteri bildirimini ya da e-postasını almaz,
 * bizim de haberimiz olmaz.
 * <p>
 * BAĞLANTILARI: RabbitMqConfig DLQ'ları tanımlar. Bu sınıf mesajları okumaz, sadece sayar.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DeadLetterCheckJob {

    private final AmqpAdmin amqpAdmin;   // kuyruklar hakkında bilgi verir

    // RabbitMqConfig'teki BÜTÜN kuyruk bean'leri. Tek tek ad yazmıyoruz: yarın eklenen DLQ da kendiliğinden izlenir
    private final List<Queue> queues;

    // @Scheduled unutulursa hata çıkmaz, uyarı da hiç gelmez (DeadLetterCheckJobTest yakalar)
    @Scheduled(fixedDelayString = "${app.messaging.dlq-check-interval}")
    @SchedulerLock(name = "dlq-check", lockAtLeastFor = "${app.messaging.dlq-check-interval}")   // aynı uyarı iki kez yazılmasın
    public void warnIfNotEmpty() {
        queues.stream()
                .map(Queue::getName)
                .filter(name -> name.endsWith(RabbitMqConfig.DLQ_SUFFIX))
                .forEach(this::warnIfNotEmpty);
    }

    private void warnIfNotEmpty(String dlqName) {
        QueueInformation dlq = amqpAdmin.getQueueInfo(dlqName);

        // null: kuyruk henüz oluşmamış
        if (dlq != null && dlq.getMessageCount() > 0) {
            // error: bir insanın bakması gerekiyor. Şirketlerde bu satır alarma bağlanır (Faz 9'da göreceğiz)
            log.error("DLQ'da işlenemeyen {} mesaj var: {}", dlq.getMessageCount(), dlqName);
        }
    }
}