package com.yunus.config;

import com.yunus.event.OrderEvent;
import org.slf4j.MDC;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.listener.ConditionalRejectingErrorHandler;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;

import java.time.Duration;

/**
 * NE İŞE YARAR? RabbitMQ'daki exchange, kuyruk ve binding'leri tanımlar; bütün consumer'ların ortak ayarını yapar.
 * RabbitAdmin, RabbitMQ'ya ilk bağlanıldığında bu bean'leri bulur ve RabbitMQ'da oluşturur.
 * <p>
 * HANGİ SORUN? İşlenemeyen mesaj 0,1 saniyede 21 kez denenip siliniyordu. Artık bekleyerek denenir,
 * yine olmazsa silinmez, DLQ'ya (ölü mektup kuyruğu) ayrılır.
 * <p>
 * BAĞLANTILARI: OutboxRelay gönderir -> bildirim kuyruğu -> NotificationConsumer
 *                                  -> e-posta kuyruğu  -> EmailConsumer
 * Olmazsa -> DLX -> o kuyruğun kendi DLQ'su -> DeadLetterCheckJob uyarır.
 */
@Configuration(proxyBeanMethods = false)
public class RabbitMqConfig {

    public static final String ORDER_EXCHANGE = "trendyol.orders";
    public static final String NOTIFICATION_QUEUE = "trendyol.notifications";
    public static final String EMAIL_QUEUE = "trendyol.emails";

    // DLX (dead letter exchange): işlenemeyen mesajları dağıtan masa. DLQ: o mesajların beklediği kuyruk
    public static final String DEAD_LETTER_EXCHANGE = "trendyol.dlx";
    public static final String DLQ_SUFFIX = ".dlq";   // DeadLetterCheckJob DLQ'ları bu ekten tanır
    public static final String NOTIFICATION_DLQ = NOTIFICATION_QUEUE + DLQ_SUFFIX;
    public static final String EMAIL_DLQ = EMAIL_QUEUE + DLQ_SUFFIX;

    // * tam bir kelime yerine geçer: order.created, order.paid ...
    private static final String ALL_ORDER_EVENTS = "order.*";

    // Dağıtım masası. Tek parametreli kurucu durable exchange oluşturur
    @Bean
    TopicExchange orderExchange() {
        return new TopicExchange(ORDER_EXCHANGE);
    }

    @Bean
    Queue notificationQueue(@Value("${app.messaging.max-retries}") int maxRetries,
                            @Value("${app.messaging.retry-delay}") Duration retryDelay) {
        return workQueue(NOTIFICATION_QUEUE, NOTIFICATION_DLQ, maxRetries, retryDelay);
    }

    // Aynı mesajın ikinci kopyası buraya düşer: e-posta sunucusu kapalıyken bildirimler etkilenmez
    @Bean
    Queue emailQueue(@Value("${app.messaging.max-retries}") int maxRetries,
                     @Value("${app.messaging.retry-delay}") Duration retryDelay) {
        return workQueue(EMAIL_QUEUE, EMAIL_DLQ, maxRetries, retryDelay);
    }

    // İki kuyruğun ortak ayarları: hata alan mesaj bekleyerek denenir, olmazsa kendi DLQ'suna gider.
    // quorum: veri güvenliği için tasarlanmış kalıcı kuyruk türü.
    // DİKKAT: RabbitMQ var olan kuyruğun bu özelliklerini değiştirmez. Burada bir değer değişirse kuyruk yeniden oluşturulmalı
    private static Queue workQueue(String name, String deadLetterQueue, int maxRetries, Duration retryDelay) {
        return QueueBuilder.durable(name).quorum()
                // İlk denemeden sonra en fazla bu kadar tekrar. Aşılırsa mesaj DLX'e gider
                .deliveryLimit(maxRetries)
                // failed: sadece hata alan mesaj bekletilir. Uygulama kapanınca geri dönen mesaj beklemez
                .withArgument("x-delayed-retry-type", "failed")
                // Bekleme her denemede artar: 10, 20, 30... saniye. Beklerken kuyruktaki diğer mesajlar akmaya devam eder
                .withArgument("x-delayed-retry-min", retryDelay.toMillis())
                // En uzun bekleme. Yazılmazsa süre hiç artmaz, her deneme ilk süre kadar bekler
                .withArgument("x-delayed-retry-max", retryDelay.toMillis() * maxRetries)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                // Hangi kuyruktan geldiği belli olsun: her kuyruğun kendi DLQ'su olur
                .deadLetterRoutingKey(deadLetterQueue)
                // DLQ "aldım" demeden mesajı asıl kuyruktan silme. Varsayılanı (at-most-once) taşırken kaybedebilir
                .withArgument("x-dead-letter-strategy", "at-least-once")
                // at-least-once bunu şart koşuyor: kuyruk dolarsa eskiyi silme, yeniyi reddet
                .overflow(QueueBuilder.Overflow.rejectPublish)
                .build();
    }

    // Dağıtım kuralı: order.* etiketli her mesaj bildirim kuyruğuna
    @Bean
    Binding notificationBinding(Queue notificationQueue, TopicExchange orderExchange) {
        return BindingBuilder.bind(notificationQueue).to(orderExchange).with(ALL_ORDER_EVENTS);
    }

    // E-posta sadece bu üç olayda gider. Diğerleri kuyruğa hiç düşmez, consumer'ın elemesi gerekmez.
    // Declarables: birden fazla tanımı tek bean'de döndürmeyi sağlar
    @Bean
    Declarables emailBindings(Queue emailQueue, TopicExchange orderExchange) {
        return new Declarables(
                BindingBuilder.bind(emailQueue).to(orderExchange).with(OrderEvent.PAID),
                BindingBuilder.bind(emailQueue).to(orderExchange).with(OrderEvent.SHIPPED),
                BindingBuilder.bind(emailQueue).to(orderExchange).with(OrderEvent.CANCELLED));
    }

    // direct: etiketi birebir eşleştirir. Mesaj, adı etikette yazan DLQ'ya gider
    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    // DLQ'ları dinleyen kod yok: mesajlar, geliştirici bakıp geri gönderene kadar bekler
    @Bean
    Queue notificationDlq() {
        return QueueBuilder.durable(NOTIFICATION_DLQ).quorum().build();
    }

    @Bean
    Binding notificationDlqBinding(Queue notificationDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(notificationDlq).to(deadLetterExchange).with(NOTIFICATION_DLQ);
    }

    @Bean
    Queue emailDlq() {
        return QueueBuilder.durable(EMAIL_DLQ).quorum().build();
    }

    @Bean
    Binding emailDlqBinding(Queue emailDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(emailDlq).to(deadLetterExchange).with(EMAIL_DLQ);
    }

    // Bütün @RabbitListener'ların ortak ayarı: NotificationConsumer da EmailConsumer da bundan yararlanır.
    // DİKKAT: Spring Boot bu türden TEK bean bekler. İkinci bir ContainerCustomizer bean'i eklenirse ikisi de uygulanmaz
    @Bean
    ContainerCustomizer<SimpleMessageListenerContainer> listenerCustomizer() {
        return container -> {
            container.setAfterReceivePostProcessors(RabbitMqConfig::copyRequestIdToMdc);
            container.setErrorHandler(errorHandler());
        };
    }

    // Consumer hata fırlatınca çalışır: kalıcı hatayı bekletmeden DLQ'ya gönderir, kalanını tekrar denemeye bırakır
    private static ConditionalRejectingErrorHandler errorHandler() {
        var handler = new ConditionalRejectingErrorHandler(new PermanentErrorStrategy());
        // Varsayılanı true: DLQ'dan geri gönderilen mesaj yine kalıcı hata alırsa onu SİLERDİ. Tekrar DLQ'ya dönsün
        handler.setDiscardFatalsWithXDeath(false);
        return handler;
    }

    // "Bu hata tekrar denemeyle düzelir mi?" kararı
    private static class PermanentErrorStrategy extends ConditionalRejectingErrorHandler.DefaultExceptionStrategy {

        @Override
        protected boolean isUserCauseFatal(Throwable cause) {
            // JacksonException: JSON bozuk ya da alan eksik. IllegalArgumentException: ör. eventId geçerli bir UUID değil.
            // İkisi de mesajın kendisindeki hata, bin kez denense de değişmez
            return cause instanceof JacksonException || cause instanceof IllegalArgumentException;
        }
    }

    // @RabbitListener metodundan ÖNCE çalışır. Metodun içinde yapsaydık hata satırı numarasız kalırdı:
    // hatayı log'a metot bittikten sonra Spring yazıyor.
    // Thread tekrar kullanılır; numarası olmayan mesajda remove şart, yoksa önceki mesajın numarası görünür
    private static Message copyRequestIdToMdc(Message mesaj) {
        if (mesaj.getMessageProperties().getHeader(RequestIdFilter.HEADER) instanceof String requestId) {
            MDC.put(RequestIdFilter.MDC_KEY, requestId);
        } else {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
        return mesaj;
    }
}