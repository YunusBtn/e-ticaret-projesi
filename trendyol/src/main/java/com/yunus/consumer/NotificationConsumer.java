package com.yunus.consumer;

import com.yunus.config.RabbitMqConfig;
import com.yunus.enums.NotificationType;
import com.yunus.event.OrderEvent;
import com.yunus.repository.ProcessedMessageRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Locale;
import java.util.UUID;

/**
 * NE İŞE YARAR? trendyol.notifications kuyruğunu dinler, her sipariş mesajı için müşteriye bildirim yazar.
 * <p>
 * HANGİ SORUN? Mesajlar kuyrukta birikiyordu, okuyan yoktu. Ayrıca aynı mesaj iki kez gelebilir;
 * bu sınıf tekrarı fark edip atlar (idempotent consumer).
 * <p>
 * BAĞLANTILARI: OutboxRelay mesajı gönderir -> RabbitMQ kuyruğu -> bu sınıf -> NotificationService bildirimi yazar.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationConsumer {

    /** Bu consumer'ın adı: hem işlenen mesajlar defterinde hem Spring'de kimliği. */
    public static final String NAME = "notification-consumer";

    private static final Locale TURKCE = Locale.forLanguageTag("tr-TR");

    private final ProcessedMessageRepository processedMessageRepository;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final JsonMapper jsonMapper;

    // @RabbitListener: kuyruğa mesaj gelince Spring bu metodu çağırır. Unutulursa hata çıkmaz,
    //   mesajlar kuyrukta sonsuza kadar birikir (NotificationConsumerTest yakalar).
    // @Transactional: defter kaydı ve bildirim birlikte kesinleşir.
    // ACK nerede? Biz yazmıyoruz: metot hatasız bitince (yani commit'ten SONRA) Spring gönderir.
    //   Metot hata fırlatırsa ack gitmez, transaction geri alınır ve mesaj yeniden denenir.
    @RabbitListener(id = NAME, queues = RabbitMqConfig.NOTIFICATION_QUEUE)
    @Transactional
    public void consume(Message mesaj) {

        // 1) Zarfı aç. Java sınıfına çevirmek yerine JSON'dan ihtiyacımız olan alanları okuyoruz:
        //    mesaja yeni alan eklenirse bu kod bozulmaz
        JsonNode zarf = jsonMapper.readTree(mesaj.getBody());
        UUID eventId = UUID.fromString(zarf.required("eventId").asString());
        String eventType = zarf.required("eventType").asString();
        JsonNode data = zarf.required("data");

        // 2) Deftere yaz. Daha önce işlendiyse bırak: metot hatasız biter, ack gider, mesaj silinir
        if (!processedMessageRepository.markProcessed(eventId, NAME)) {
            log.info("Mesaj daha önce işlenmiş, atlandı: eventId={}", eventId);
            return;
        }

        // 3) Bu olay için ne yazacağız?
        Bildirim bildirim = bildirimHazirla(eventType, data);
        if (bildirim == null) {
            // Tanımadığımız olay türü hata değildir: ileride eklenen bir olay bu consumer'ı durdurmasın
            log.warn("Bildirimi olmayan olay türü, atlandı: eventType={}, eventId={}", eventType, eventId);
            return;
        }

        // 4) Mesaj beklerken kullanıcı hesabını silmiş olabilir. Tekrar denemek işe yaramaz, atla
        long userId = data.required("userId").asLong();
        if (!userRepository.existsByIdAndDeletedAtIsNull(userId)) {
            log.info("Kullanıcı artık yok, bildirim yazılmadı: userId={}, eventId={}", userId, eventId);
            return;
        }

        // 5) Bildirimi yaz
        notificationService.createNotification(userId, bildirim.metin(), bildirim.tur());
        // Yolculuğun son satırı. requestId'yi RabbitMqConfig.requestIdCustomizer MDC'ye koydu, satıra kendiliğinden eklenir
        log.info("Bildirim oluşturuldu: eventType={}, eventId={}, userId={}", eventType, eventId, userId);
    }

    // required(...): alan yoksa boş değerle devam etmek yerine hata verir. Eksik mesaj sessizce geçmesin
    private static Bildirim bildirimHazirla(String eventType, JsonNode data) {
        String siparis = data.required("orderId").asLong() + " numaralı siparişiniz";
        return switch (eventType) {
            case OrderEvent.CREATED -> new Bildirim(NotificationType.ORDER_CREATED,
                    siparis + " alındı. Tutar: " + tutar(data));
            case OrderEvent.PAID -> new Bildirim(NotificationType.PAYMENT_SUCCESS,
                    siparis + "in ödemesi alındı. Tutar: " + tutar(data));
            case OrderEvent.CANCELLED -> new Bildirim(NotificationType.ORDER_CANCELLED,
                    siparis + iptalNedeni(data) + " iptal edildi.");
            case OrderEvent.SHIPPED -> new Bildirim(NotificationType.ORDER_SHIPPED,
                    siparis + " kargoya verildi.");
            case OrderEvent.DELIVERED -> new Bildirim(NotificationType.ORDER_DELIVERED,
                    siparis + " teslim edildi.");
            default -> null;
        };
    }

    private static String iptalNedeni(JsonNode data) {
        boolean sureDoldu = OrderEvent.CancelReason.TIMEOUT.name().equals(data.required("reason").asString());
        return sureDoldu ? " ödeme süresi dolduğu için" : " isteğiniz üzerine";
    }

    // 1249.9 -> "1.249,90 TL"
    private static String tutar(JsonNode data) {
        return String.format(TURKCE, "%,.2f TL", data.required("totalPrice").decimalValue());
    }

    /** Hazırlanan bildirimin türü ve metni; sadece bu sınıfın içinde kullanılır. */
    private record Bildirim(NotificationType tur, String metin) {
    }
}