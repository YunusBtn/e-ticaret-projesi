package com.yunus.integration;

import com.yunus.config.RabbitMqConfig;
import com.yunus.config.RequestIdFilter;
import com.yunus.consumer.NotificationConsumer;
import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.NotificationType;
import com.yunus.enums.Role;
import com.yunus.event.OrderEvent;
import com.yunus.exception.BusinessException;
import com.yunus.model.UserPrincipal;
import com.yunus.outbox.OutboxRelay;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.NotificationService;
import com.yunus.service.OrderService;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@DisplayName("Bildirim consumer'ı: mesaj bildirime dönüşür, tekrar gelen mesaj atlanır")
class NotificationConsumerTest extends AbstractIntegrationTest {

    @Autowired NotificationConsumer consumer;
    @Autowired RabbitListenerEndpointRegistry listenerRegistry;   // @RabbitListener'ları açıp kapatır
    @Autowired OrderService orderService;
    @Autowired NotificationService notificationService;
    @Autowired OutboxRelay outboxRelay;
    @Autowired UserRepository userRepository;
    @Autowired ProductRepository productRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired RabbitTemplate rabbitTemplate;

    private User musteri;

    @BeforeEach
    void hazirla() {
        temizle();
        String ek = UUID.randomUUID().toString().substring(0, 8);
        musteri = userRepository.save(User.builder()
                .username("bildirim-" + ek)
                .email("bildirim-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
    }

    @AfterEach
    void temizle() {
        jdbcTemplate.update("delete from trendyol.outbox_events");
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
    }

    private static Message mesaj(UUID eventId, String eventType, String data) {
        String json = """
                {"eventId":"%s","eventType":"%s","version":1,"occurredAt":"2026-12-25T10:00:00Z","data":%s}
                """.formatted(eventId, eventType, data);
        return MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8)).build();
    }

    private String odemeVerisi() {
        return "{\"orderId\":42,\"userId\":%d,\"totalPrice\":1249.90}".formatted(musteri.getId());
    }

    private List<String> bildirimler() {
        return jdbcTemplate.queryForList(
                "select type || ' | ' || message from trendyol.notifications where user_id = ? order by id",
                String.class, musteri.getId());
    }

    private int islenmeKaydi(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from trendyol.processed_messages where event_id = ?", Integer.class, eventId);
    }

    @Test
    @DisplayName("uçtan uca: sipariş verilir → outbox → RabbitMQ → consumer → bildirim oluşur")
    void uctanUca() {
        Long urunId = productRepository.save(Product.builder()
                .name("Kitap").description("Bildirim testi").price(BigDecimal.TEN).stockQuantity(10)
                .build()).getId();
        OrderItemRequest kalem = new OrderItemRequest();
        kalem.setProductId(urunId);
        kalem.setQuantity(3);
        OrderRequest istek = new OrderRequest();
        istek.setItems(List.of(kalem));

        // @RabbitListener unutulursa bu null olur
        MessageListenerContainer dinleyici = listenerRegistry.getListenerContainer(NotificationConsumer.NAME);
        assertThat(dinleyici).isNotNull();
        dinleyici.start();
        try {
            Long siparisId = orderService.createOrder(istek, new UserPrincipal(musteri)).getId();
            outboxRelay.publishBatch();

            // Consumer başka bir thread'de çalışır: sonucu hemen beklemek yerine en fazla 10 sn yokluyoruz
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(bildirimler()).containsExactly(
                            "ORDER_CREATED | " + siparisId + " numaralı siparişiniz alındı. Tutar: 30,00 TL"));
        } finally {
            dinleyici.stop();   // diğer testler kuyruğu kendileri okuyor
        }
    }

    @Test
    @DisplayName("requestId log'da kesintisiz: consumer'ın başarı satırında da Spring'in hata satırında da görünür")
    @ExtendWith(OutputCaptureExtension.class)
    void requestId_logdaTasinir(CapturedOutput log) {
        MessageListenerContainer dinleyici = listenerRegistry.getListenerContainer(NotificationConsumer.NAME);
        dinleyici.start();
        try {
            rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID,
                    numarali(mesaj(UUID.randomUUID(), OrderEvent.PAID, odemeVerisi()), "basarili1"));
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(log.getOut()).containsPattern("\\[basarili1].*Bildirim oluşturuldu"));

            // Numarasız mesaj, önceki mesajın numarasını devralmamalı (aynı thread tekrar kullanılır)
            UUID numarasiz = UUID.randomUUID();
            rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID,
                    mesaj(numarasiz, OrderEvent.PAID, odemeVerisi()));
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(log.getOut()).containsPattern("INFO \\[] .*Bildirim oluşturuldu.*" + numarasiz));

            // totalPrice eksik: metot hata verir, hatayı Spring yazar
            rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID,
                    numarali(mesaj(UUID.randomUUID(), OrderEvent.PAID,
                            "{\"orderId\":42,\"userId\":1}"), "hatali123"));
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(log.getOut()).containsPattern("WARN \\[hatali123].*listener failed"));
        } finally {
            dinleyici.stop();
        }
    }

    private static Message numarali(Message mesaj, String requestId) {
        mesaj.getMessageProperties().setHeader(RequestIdFilter.HEADER, requestId);
        return mesaj;
    }

    @Test
    @DisplayName("aynı mesaj iki kez gelirse tek bildirim oluşur")
    void tekrarGelenMesaj_atlanir() {
        UUID eventId = UUID.randomUUID();

        consumer.consume(mesaj(eventId, "order.paid", odemeVerisi()));
        consumer.consume(mesaj(eventId, "order.paid", odemeVerisi()));

        assertThat(bildirimler()).hasSize(1);
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("her olay doğru tür ve metinle yazılır (yeni türler CHECK kısıtından geçer)")
    @CsvSource(delimiter = ';', value = {
            "order.created;   CUSTOMER; ORDER_CREATED | 42 numaralı siparişiniz alındı. Tutar: 1.249,90 TL",
            "order.paid;      CUSTOMER; PAYMENT_SUCCESS | 42 numaralı siparişinizin ödemesi alındı. Tutar: 1.249,90 TL",
            "order.cancelled; CUSTOMER; ORDER_CANCELLED | 42 numaralı siparişiniz isteğiniz üzerine iptal edildi.",
            "order.cancelled; TIMEOUT;  ORDER_CANCELLED | 42 numaralı siparişiniz ödeme süresi dolduğu için iptal edildi.",
            "order.shipped;   CUSTOMER; ORDER_SHIPPED | 42 numaralı siparişiniz kargoya verildi.",
            "order.delivered; CUSTOMER; ORDER_DELIVERED | 42 numaralı siparişiniz teslim edildi."
    })
    void herOlay_dogruMetinleYazilir(String eventType, String neden, String beklenen) {
        // Mesajda consumer'ın tanımadığı bir alan da var (yeniAlan): sorun çıkarmamalı
        String data = "{\"orderId\":42,\"userId\":%d,\"totalPrice\":1249.90,\"reason\":\"%s\",\"yeniAlan\":1}"
                .formatted(musteri.getId(), neden);

        consumer.consume(mesaj(UUID.randomUUID(), eventType, data));

        assertThat(bildirimler()).containsExactly(beklenen);
    }

    @Test
    @DisplayName("silinmiş kullanıcıya bildirim yazılmaz, mesaj hata vermeden biter")
    void silinmisKullanici_atlanir() {
        musteri.setDeletedAt(LocalDateTime.now());
        userRepository.save(musteri);

        consumer.consume(mesaj(UUID.randomUUID(), "order.paid", odemeVerisi()));

        assertThat(bildirimler()).isEmpty();
        // Servis de kendi başına korur: başka biri doğrudan çağırsa bile yazılmaz
        assertThatThrownBy(() -> notificationService.createNotification(
                musteri.getId(), "deneme", NotificationType.ORDER_CREATED))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("tanınmayan olay türü consumer'ı durdurmaz")
    void bilinmeyenOlay_atlanir() {
        consumer.consume(mesaj(UUID.randomUUID(), "order.returned", odemeVerisi()));

        assertThat(bildirimler()).isEmpty();
    }

    @Test
    @DisplayName("işleme yarıda hata verirse \"işlendi\" kaydı da geri alınır: mesaj yeniden denenebilir")
    void hataOlursa_islendiKaydiDaGeriAlinir() {
        UUID eventId = UUID.randomUUID();
        String tutarsiz = "{\"orderId\":42,\"userId\":%d}".formatted(musteri.getId());   // totalPrice eksik

        assertThatThrownBy(() -> consumer.consume(mesaj(eventId, "order.paid", tutarsiz)))
                .isInstanceOf(RuntimeException.class);
        assertThat(islenmeKaydi(eventId)).isZero();

        consumer.consume(mesaj(eventId, "order.paid", odemeVerisi()));   // düzelen mesaj işlenir
        assertThat(bildirimler()).hasSize(1);
    }
}