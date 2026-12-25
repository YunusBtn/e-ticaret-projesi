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

@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationConsumer {

    public static final String NAME = "notification-consumer";

    private static final Locale TURKCE = Locale.forLanguageTag("tr-TR");

    private final ProcessedMessageRepository processedMessageRepository;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final JsonMapper jsonMapper;

    @RabbitListener(id = NAME, queues = RabbitMqConfig.NOTIFICATION_QUEUE)
    @Transactional
    public void consume(Message mesaj) {

        JsonNode zarf = jsonMapper.readTree(mesaj.getBody());
        UUID eventId = UUID.fromString(zarf.required("eventId").asString());
        String eventType = zarf.required("eventType").asString();
        JsonNode data = zarf.required("data");

        if (!processedMessageRepository.markProcessed(eventId, NAME)) {
            log.info("Mesaj daha önce işlenmiş, atlandı: eventId={}", eventId);
            return;
        }

        Bildirim bildirim = bildirimHazirla(eventType, data);
        if (bildirim == null) {
            log.warn("Bildirimi olmayan olay türü, atlandı: eventType={}, eventId={}", eventType, eventId);
            return;
        }

        long userId = data.required("userId").asLong();
        if (!userRepository.existsByIdAndDeletedAtIsNull(userId)) {
            log.info("Kullanıcı artık yok, bildirim yazılmadı: userId={}, eventId={}", userId, eventId);
            return;
        }

        notificationService.createNotification(userId, bildirim.metin(), bildirim.tur());
    }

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

    private static String tutar(JsonNode data) {
        return String.format(TURKCE, "%,.2f TL", data.required("totalPrice").decimalValue());
    }

    private record Bildirim(NotificationType tur, String metin) {
    }
}