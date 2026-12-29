package com.yunus.integration;

import com.yunus.config.RabbitMqConfig;
import com.yunus.consumer.EmailConsumer;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageListenerContainer;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

// E-postalar gerçekten SMTP ile Mailpit'e gidiyor; test kutuya bakıp müşterinin göreceği şeyi okuyor.
@DisplayName("E-posta consumer'ı: mesaj e-postaya dönüşür, bildirimden bağımsız çalışır")
class EmailConsumerTest extends AbstractIntegrationTest {

    @Autowired EmailConsumer consumer;
    @Autowired NotificationConsumer notificationConsumer;
    @Autowired RabbitListenerEndpointRegistry listenerRegistry;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;
    @Autowired JavaMailSenderImpl mailSender;
    @Value("${test.mailpit.url}") String mailpitUrl;

    private RestClient mailpit;
    private User musteri;
    private String smtpHost;
    private int smtpPort;
    private Properties smtpAyarlari;

    @BeforeEach
    void hazirla() {
        mailpit = RestClient.create(mailpitUrl);
        smtpHost = mailSender.getHost();
        smtpPort = mailSender.getPort();
        smtpAyarlari = mailSender.getJavaMailProperties();
        kuyruklariBosalt();
        String ek = UUID.randomUUID().toString().substring(0, 8);
        musteri = userRepository.save(User.builder()
                .username("eposta-" + ek).email("eposta-" + ek + "@test.invalid").role(Role.USER)
                .build());
    }

    @AfterEach
    void temizle() {
        // Bazı testler e-posta sunucusunu "bozuyor", eski haline getir
        mailSender.setHost(smtpHost);
        mailSender.setPort(smtpPort);
        mailSender.setJavaMailProperties(smtpAyarlari);
        kuyruklariBosalt();
    }

    private void kuyruklariBosalt() {
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_DLQ);
        amqpAdmin.purgeQueue(RabbitMqConfig.EMAIL_QUEUE);
        amqpAdmin.purgeQueue(RabbitMqConfig.EMAIL_DLQ);
    }

    private static Message mesaj(UUID eventId, String eventType, String data) {
        String json = """
                {"eventId":"%s","eventType":"%s","version":1,"data":%s}
                """.formatted(eventId, eventType, data);
        return MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8)).build();
    }

    private String odemeVerisi() {
        return "{\"orderId\":42,\"userId\":%d,\"totalPrice\":1249.90}".formatted(musteri.getId());
    }

    // Bu müşterinin adresine gelen e-postaların listesi
    private JsonNode gelenler() {
        return mailpit.get().uri("/api/v1/search?query={q}", "to:" + musteri.getEmail())
                .retrieve().body(JsonNode.class).required("messages");
    }

    private JsonNode tekEposta() {
        JsonNode gelenler = gelenler();
        assertThat(gelenler.size()).isEqualTo(1);
        return mailpit.get().uri("/api/v1/message/{id}", gelenler.get(0).required("ID").asString())
                .retrieve().body(JsonNode.class);
    }

    private int islenmeKaydi(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from trendyol.processed_messages where event_id = ? and consumer = ?",
                Integer.class, eventId, EmailConsumer.NAME);
    }

    @Test
    @DisplayName("exchange'e giden tek mesaj hem e-posta olur hem bildirim kuyruğuna düşer")
    void ayniMesaj_ikiKuyrugaKopyalanir() {
        MessageListenerContainer dinleyici = listenerRegistry.getListenerContainer(EmailConsumer.NAME);
        assertThat(dinleyici).as("@RabbitListener unutulmuş").isNotNull();
        dinleyici.start();
        try {
            rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID,
                    mesaj(UUID.randomUUID(), OrderEvent.PAID, odemeVerisi()));

            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(gelenler().size()).isEqualTo(1));
        } finally {
            dinleyici.stop();
        }
        // Bildirim consumer'ı kapalı: onun kopyası kuyruğunda bekliyor
        assertThat(rabbitTemplate.receive(RabbitMqConfig.NOTIFICATION_QUEUE, 5_000)).isNotNull();
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("her olay doğru konu ve metinle gider")
    @CsvSource(delimiter = ';', value = {
            "order.paid;      CUSTOMER; 42 numaralı siparişinizin ödemesi alındı; 42 numaralı siparişinizin ödemesi alındı. Tutar: 1.249,90 TL",
            "order.shipped;   CUSTOMER; 42 numaralı siparişiniz kargoya verildi;  42 numaralı siparişiniz kargoya verildi.",
            "order.cancelled; CUSTOMER; 42 numaralı siparişiniz iptal edildi;     42 numaralı siparişiniz isteğiniz üzerine iptal edildi.",
            "order.cancelled; TIMEOUT;  42 numaralı siparişiniz iptal edildi;     42 numaralı siparişiniz ödeme süresi dolduğu için iptal edildi."
    })
    void herOlay_dogruMetinleGider(String eventType, String neden, String konu, String govde) {
        String data = "{\"orderId\":42,\"userId\":%d,\"totalPrice\":1249.90,\"reason\":\"%s\"}"
                .formatted(musteri.getId(), neden);

        consumer.consume(mesaj(UUID.randomUUID(), eventType, data));

        JsonNode eposta = tekEposta();
        assertThat(eposta.required("Subject").asString()).isEqualTo(konu);
        assertThat(eposta.required("From").required("Address").asString()).isEqualTo("siparis@trendyol.local");
        // HTML etiketlerini ve satır sonlarını at: müşterinin ekranda okuduğu metin kalsın
        String metin = eposta.required("HTML").asString()
                .replaceAll("(?s)<head>.*</head>", "").replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").strip();
        assertThat(metin).isEqualTo("Trendyol Merhaba " + musteri.getUsername() + ", " + govde
                + " Bu e-posta otomatik gönderildi, lütfen yanıtlamayın.");
    }

    @Test
    @DisplayName("bildirim aynı mesajı önce işlese de e-posta gider; mesaj tekrar gelirse ikinci e-posta gitmez")
    void bildirimdenBagimsiz_tekrarGelenAtlanir() {
        Message mesaj = mesaj(UUID.randomUUID(), OrderEvent.PAID, odemeVerisi());

        notificationConsumer.consume(mesaj);
        consumer.consume(mesaj);
        consumer.consume(mesaj);

        assertThat(gelenler().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("e-posta sunucusu kapalıysa \"gönderildi\" kaydı kalmaz; sunucu açılınca aynı mesaj gönderilir")
    void sunucuKapali_mesajYenidenDenenebilir() {
        UUID eventId = UUID.randomUUID();
        Message mesaj = mesaj(eventId, OrderEvent.PAID, odemeVerisi());
        mailSender.setPort(1);   // bu kapıyı dinleyen yok

        assertThatThrownBy(() -> consumer.consume(mesaj)).isInstanceOf(MailException.class);
        assertThat(islenmeKaydi(eventId)).isZero();

        mailSender.setPort(smtpPort);
        consumer.consume(mesaj);
        assertThat(gelenler().size()).isEqualTo(1);
        assertThat(islenmeKaydi(eventId)).isEqualTo(1);
    }

    @Test
    @DisplayName("cevap vermeyen e-posta sunucusu consumer'ı kilitlemez")
    void susanSunucu_kilitlemez() throws IOException {
        // Üçü de application.properties'te yazılı olmalı; yazılmazsa bekleme sınırsız
        assertThat(smtpAyarlari).containsKeys(
                "mail.smtp.connectiontimeout", "mail.smtp.timeout", "mail.smtp.writetimeout");
        Properties kisa = new Properties();
        kisa.putAll(smtpAyarlari);
        kisa.setProperty("mail.smtp.timeout", "300");   // test 10 saniye beklemesin

        try (ServerSocket susan = new ServerSocket(0)) {   // bağlantıyı kabul eder, tek kelime etmez
            mailSender.setPort(susan.getLocalPort());
            mailSender.setHost("localhost");
            mailSender.setJavaMailProperties(kisa);

            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> consumer.consume(
                            mesaj(UUID.randomUUID(), OrderEvent.PAID, odemeVerisi())))
                            .isInstanceOf(MailException.class));
        }
    }

    @Test
    @DisplayName("işlenemeyen mesaj e-postanın kendi DLQ'suna gider, bildiriminkine değil")
    void kendiDlqsunaGider() {
        MessageListenerContainer dinleyici = listenerRegistry.getListenerContainer(EmailConsumer.NAME);
        dinleyici.start();
        try {
            rabbitTemplate.send(RabbitMqConfig.ORDER_EXCHANGE, OrderEvent.PAID, mesaj(UUID.randomUUID(),
                    OrderEvent.PAID, "{\"orderId\":42,\"userId\":%d}".formatted(musteri.getId())));   // totalPrice yok

            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(amqpAdmin.getQueueInfo(RabbitMqConfig.EMAIL_DLQ).getMessageCount()).isEqualTo(1));
        } finally {
            dinleyici.stop();
        }
        assertThat(amqpAdmin.getQueueInfo(RabbitMqConfig.NOTIFICATION_DLQ).getMessageCount()).isZero();
        assertThat(gelenler().size()).isZero();
    }

    @Test
    @DisplayName("silinmiş kullanıcıya ve tanınmayan olaya e-posta gitmez, consumer durmaz")
    void gonderilmeyecekDurumlar() {
        consumer.consume(mesaj(UUID.randomUUID(), "order.returned", odemeVerisi()));

        musteri.setDeletedAt(LocalDateTime.now());
        userRepository.save(musteri);
        consumer.consume(mesaj(UUID.randomUUID(), OrderEvent.PAID, odemeVerisi()));

        assertThat(gelenler().size()).isZero();
    }

    @Test
    @DisplayName("kullanıcı adındaki HTML e-postada çalışmaz, düz yazı olarak görünür")
    void kullaniciAdindakiHtml_zararsiz() {
        musteri.setUsername("<b>" + musteri.getUsername() + "</b>");
        musteri = userRepository.save(musteri);

        consumer.consume(mesaj(UUID.randomUUID(), OrderEvent.SHIPPED, odemeVerisi()));

        assertThat(tekEposta().required("HTML").asString()).contains("&lt;b&gt;eposta-").doesNotContain("<b>eposta-");
    }
}