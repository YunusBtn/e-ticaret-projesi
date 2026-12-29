package com.yunus.support;

import com.yunus.config.RabbitMqConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RabbitMQ altyapısı (Testcontainers)")
class RabbitMqBaglantiTest extends AbstractIntegrationTest {

    private static final long BEKLEME_MS = 5_000;

    @Autowired
    AmqpAdmin amqpAdmin;             // RabbitMQ'da kuyruk/exchange yönetir

    @Autowired
    RabbitTemplate rabbitTemplate;   // mesaj gönderir ve alır

    @Autowired
    Queue notificationQueue;         // RabbitMqConfig'teki tanım

    // Testler aynı kuyrukları paylaşır: başka testten kalan mesaj sonucu bozmasın
    @BeforeEach
    void kuyruklariBosalt() {
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
        amqpAdmin.purgeQueue(RabbitMqConfig.EMAIL_QUEUE);
    }

    @Test
    @DisplayName("bildirim kuyruğu RabbitMQ'da oluştu; kalıcı ve quorum türünde")
    void bildirimKuyruguOlusur() {
        assertThat(amqpAdmin.getQueueInfo(RabbitMqConfig.NOTIFICATION_QUEUE)).isNotNull();

        assertThat(notificationQueue.isDurable()).isTrue();
        assertThat(notificationQueue.getArguments()).containsEntry("x-queue-type", "quorum");
    }

    @Test
    @DisplayName("order.* bildirim kuyruğuna, üç olayın kopyası e-posta kuyruğuna düşer; başka etiket düşmez")
    void sadeceSiparisMesajlariKuyrugaDuser() {
        List<Object> etiketler = List.of(
                "order.created", "order.paid", "order.cancelled", "order.shipped", "order.delivered");

        // Kurala uymuyor: kuyruğa hiç düşmemeli
        rabbitTemplate.convertAndSend(RabbitMqConfig.ORDER_EXCHANGE, "payment.created", "bu gelmemeli");
        for (Object etiket : etiketler) {
            rabbitTemplate.convertAndSend(RabbitMqConfig.ORDER_EXCHANGE, (String) etiket, etiket);
        }

        List<Object> gelenler = new ArrayList<>();
        for (int i = 0; i < etiketler.size(); i++) {
            gelenler.add(rabbitTemplate.receiveAndConvert(RabbitMqConfig.NOTIFICATION_QUEUE, BEKLEME_MS));
        }

        // Sıra önemsiz: tek tek convertAndSend sırayı garanti etmez (sırayı OutboxRelayTest sınıyor)
        assertThat(gelenler).containsExactlyInAnyOrderElementsOf(etiketler);
        assertThat(rabbitTemplate.receiveAndConvert(RabbitMqConfig.NOTIFICATION_QUEUE, 500)).isNull();   // fazlası yok

        // Aynı mesajların kopyası e-posta kuyruğuna da düştü, ama sadece e-posta gerektiren üçü
        List<Object> epostalar = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            epostalar.add(rabbitTemplate.receiveAndConvert(RabbitMqConfig.EMAIL_QUEUE, BEKLEME_MS));
        }
        assertThat(epostalar).containsExactlyInAnyOrder("order.paid", "order.shipped", "order.cancelled");
        assertThat(rabbitTemplate.receiveAndConvert(RabbitMqConfig.EMAIL_QUEUE, 500)).isNull();
    }
}