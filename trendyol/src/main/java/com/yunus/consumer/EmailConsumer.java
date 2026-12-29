package com.yunus.consumer;

import com.yunus.config.RabbitMqConfig;
import com.yunus.entity.User;
import com.yunus.event.OrderEvent;
import com.yunus.repository.ProcessedMessageRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * NE İŞE YARAR? trendyol.emails kuyruğunu dinler; ödeme, kargo ve iptalde müşteriye e-posta gönderir.
 * <p>
 * HANGİ SORUN? Uygulamaya girmeyen müşteri siparişindeki gelişmeyi öğrenemiyordu. Kendi kuyruğu olduğu için
 * e-posta sunucusu kapansa bile bildirimler etkilenmez.
 * <p>
 * BAĞLANTILARI: OutboxRelay -> RabbitMQ -> bu sınıf -> EmailService -> SMTP sunucusu.
 * NotificationConsumer aynı mesajın diğer kopyasını işler; ikisi birbirini tanımaz.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EmailConsumer {

    public static final String NAME = "email-consumer";

    private static final String SABLON = "email/order";   // resources/templates/email/order.html

    private final ProcessedMessageRepository processedMessageRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final JsonMapper jsonMapper;

    // SIRA ÖNEMLİ: "işledim" satırı yazılır -> e-posta gider -> metot biter -> COMMIT.
    //   E-posta gitmezse hata çıkar, satır geri alınır, mesaj tekrar denenir: e-posta KAYBOLMAZ.
    //   E-posta gittikten sonra commit'ten önce uygulama çökerse ikinci kez gider: nadir, bilerek kabul ettik.
    @RabbitListener(id = NAME, queues = RabbitMqConfig.EMAIL_QUEUE)
    @Transactional
    public void consume(Message mesaj) {

        // 1) Zarfı aç
        JsonNode zarf = jsonMapper.readTree(mesaj.getBody());
        UUID eventId = UUID.fromString(zarf.required("eventId").asString());
        String eventType = zarf.required("eventType").asString();
        JsonNode data = zarf.required("data");

        // 2) Deftere KENDİ adımızla yaz. NotificationConsumer aynı eventId'yi işlemiş olabilir, o bizi durdurmaz
        if (!processedMessageRepository.markProcessed(eventId, NAME)) {
            log.info("E-posta daha önce gönderilmiş, atlandı: eventId={}", eventId);
            return;
        }

        // 3) Bu olay için ne yazacağız?
        Eposta eposta = epostaHazirla(eventType, data);
        if (eposta == null) {
            log.warn("E-postası olmayan olay türü, atlandı: eventType={}, eventId={}", eventType, eventId);
            return;
        }

        // 4) Adres mesajda yok, göndermeden hemen önce okuyoruz: müşteri değiştirdiyse yenisine gider
        long userId = data.required("userId").asLong();
        Optional<User> musteri = userRepository.findByIdAndDeletedAtIsNull(userId);
        if (musteri.isEmpty()) {
            log.info("Kullanıcı artık yok, e-posta gönderilmedi: userId={}, eventId={}", userId, eventId);
            return;
        }

        // 5) Gönder
        eposta.degerler().put("username", musteri.get().getUsername());
        emailService.send(musteri.get().getEmail(), eposta.konu(), SABLON, eposta.degerler());
        // Adresi log'a yazmıyoruz: kişisel veri. userId ile gerektiğinde bulunur
        log.info("E-posta gönderildi: eventType={}, eventId={}, userId={}", eventType, eventId, userId);
    }

    // Konu burada, gövde şablonda. Yeni olay eklenirse ikisine de eklenmeli (EmailConsumerTest her olayı sınıyor)
    private static Eposta epostaHazirla(String eventType, JsonNode data) {
        long orderId = data.required("orderId").asLong();
        Map<String, Object> degerler = new HashMap<>(Map.of("eventType", eventType, "orderId", orderId));
        String siparis = orderId + " numaralı siparişiniz";

        return switch (eventType) {
            case OrderEvent.PAID -> {
                degerler.put("totalPrice", data.required("totalPrice").decimalValue());
                yield new Eposta(siparis + "in ödemesi alındı", degerler);
            }
            case OrderEvent.SHIPPED -> new Eposta(siparis + " kargoya verildi", degerler);
            case OrderEvent.CANCELLED -> {
                degerler.put("timeout",
                        OrderEvent.CancelReason.TIMEOUT.name().equals(data.required("reason").asString()));
                yield new Eposta(siparis + " iptal edildi", degerler);
            }
            default -> null;
        };
    }

    /** Konu ve şablona gidecek değerler; sadece bu sınıfın içinde kullanılır. */
    private record Eposta(String konu, Map<String, Object> degerler) {
    }
}