package com.yunus.integration;

import com.yunus.config.RabbitMqConfig;
import com.yunus.config.RequestIdFilter;
import com.yunus.consumer.NotificationConsumer;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.event.OrderEvent;
import com.yunus.repository.UserRepository;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageListenerContainer;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Geçici hatayı taklit etmek yerine gerçekten çıkarıyoruz: bildirim tablosunun adını değiştirince yazma
// başarısız olur, geri çevirince düzelir. Tıpkı kısa süreliğine kapanan veritabanı gibi.
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Retry ve DLQ: geçici hata bekleyip tekrar denenir, kalıcı hata doğrudan DLQ'ya gider")
class RetryVeDlqTest extends AbstractIntegrationTest {

    private static final long BEKLEME_MS = 10_000;
    private static final String HATA_SATIRI = "Execution of Rabbit message listener failed.";   // nokta önemli: Spring kalıcı hatada benzer bir satır daha yazıyor

    @Autowired RabbitListenerEndpointRegistry listenerRegistry;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;

    private MessageListenerContainer dinleyici;
    private Long musteriId;
    private boolean tabloBozuk;

    @BeforeEach
    void hazirla() {
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_DLQ);
        String ek = UUID.randomUUID().toString().substring(0, 8);
        musteriId = userRepository.save(User.builder()
                .username("retry-" + ek).email("retry-" + ek + "@test.invalid").role(Role.USER)
                .build()).getId();
        dinleyici = listenerRegistry.getListenerContainer(NotificationConsumer.NAME);
        dinleyici.start();
    }

    @AfterEach
    void temizle() {
        dinleyici.stop();
        tabloyuDuzelt();   // test yarıda kalsa bile diğer testler bozuk tabloyla karşılaşmasın
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_DLQ);
    }

    private void tabloyuBoz() {
        jdbcTemplate.execute("alter table trendyol.notifications rename to notifications_bozuk");
        tabloBozuk = true;
    }

    private void tabloyuDuzelt() {
        if (tabloBozuk) {
            jdbcTemplate.execute("alter table trendyol.notifications_bozuk rename to notifications");
            tabloBozuk = false;
        }
    }

    private void gonder(UUID eventId, String data) {
        String json = """
                {"eventId":"%s","eventType":"order.paid","version":1,"data":%s}
                """.formatted(eventId, data);
        rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID,
                MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
                        .setHeader(RequestIdFilter.HEADER, "a1b2c3d4").build());
    }

    private String gecerliVeri() {
        return "{\"orderId\":42,\"userId\":%d,\"totalPrice\":50}".formatted(musteriId);
    }

    private int bildirimSayisi() {
        return jdbcTemplate.queryForObject(
                "select count(*) from trendyol.notifications where user_id = ?", Integer.class, musteriId);
    }

    private static int denemeSayisi(CapturedOutput log) {
        return log.getOut().split(Pattern.quote(HATA_SATIRI), -1).length - 1;
    }

    private long dlqdakiMesaj() {
        return amqpAdmin.getQueueInfo(RabbitMqConfig.NOTIFICATION_DLQ).getMessageCount();
    }

    // Panelden "geri gönder" yapmanın kod karşılığı: DLQ'dan al, header'larıyla birlikte asıl kuyruğa koy
    private Message dlqdanGeriGonder() {
        Message mesaj = rabbitTemplate.receive(RabbitMqConfig.NOTIFICATION_DLQ, BEKLEME_MS);
        assertThat(mesaj).isNotNull();
        rabbitTemplate.send("", RabbitMqConfig.NOTIFICATION_QUEUE, mesaj);
        return mesaj;
    }

    @Test
    @DisplayName("geçici hata: sorun düzelince sonraki denemede bildirim oluşur, DLQ boş kalır")
    void geciciHata_tekrarDenenir(CapturedOutput log) {
        tabloyuBoz();
        gonder(UUID.randomUUID(), gecerliVeri());
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(denemeSayisi(log)).isPositive());

        tabloyuDuzelt();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(bildirimSayisi()).isEqualTo(1));
        assertThat(dlqdakiMesaj()).isZero();
    }

    @Test
    @DisplayName("düzelmeyen hata: 1 + 5 denemeden sonra DLQ'ya gider; geri gönderilince işlenir")
    void duzelmeyenHata_dlqyaGiderVeGeriGonderilebilir(CapturedOutput log) {
        tabloyuBoz();
        long baslangic = System.nanoTime();
        gonder(UUID.randomUUID(), gecerliVeri());
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(dlqdakiMesaj()).isEqualTo(1));

        assertThat(denemeSayisi(log)).isEqualTo(6);
        // 100+200+300+400+500 ms. Süre artmasaydı 500 ms, hiç beklenmeseydi 100 ms civarında biterdi
        assertThat(Duration.ofNanos(System.nanoTime() - baslangic)).isGreaterThan(Duration.ofMillis(1_400));

        tabloyuDuzelt();
        Message mesaj = dlqdanGeriGonder();

        // requestId DLQ'da da duruyor: mesajın hangi istekten doğduğu bulunabilir
        assertThat(mesaj.getMessageProperties().getHeaders()).containsEntry(RequestIdFilter.HEADER, "a1b2c3d4");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(bildirimSayisi()).isEqualTo(1));
    }

    @Test
    @DisplayName("kalıcı hata: tek denemede DLQ'ya gider; geri gönderilip yine hata alırsa silinmez, DLQ'ya döner")
    void kaliciHata_beklemedenDlqyaGider(CapturedOutput log) {
        gonder(UUID.randomUUID(), "{\"orderId\":42,\"userId\":%d}".formatted(musteriId));   // totalPrice yok
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(dlqdakiMesaj()).isEqualTo(1));
        assertThat(denemeSayisi(log)).isEqualTo(1);

        dlqdanGeriGonder();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(denemeSayisi(log)).isEqualTo(2);
            assertThat(dlqdakiMesaj()).isEqualTo(1);
        });
    }
}