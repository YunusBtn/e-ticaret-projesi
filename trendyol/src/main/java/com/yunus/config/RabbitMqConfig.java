package com.yunus.config;

import org.slf4j.MDC;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// RabbitMQ'daki exchange, kuyruk ve binding tanımları + consumer'ların ortak ayarı (requestId).
// RabbitAdmin, RabbitMQ'ya ilk bağlanıldığında bu bean'leri bulur ve RabbitMQ'da oluşturur.
@Configuration(proxyBeanMethods = false)
public class RabbitMqConfig {

    public static final String ORDER_EXCHANGE = "trendyol.orders";
    public static final String NOTIFICATION_QUEUE = "trendyol.notifications";

    // * tam bir kelime yerine geçer: order.created, order.paid ...
    private static final String ALL_ORDER_EVENTS = "order.*";

    // Dağıtım masası. Tek parametreli kurucu durable exchange oluşturur
    @Bean
    TopicExchange orderExchange() {
        return new TopicExchange(ORDER_EXCHANGE);
    }

    // quorum: veri güvenliği için tasarlanmış kalıcı kuyruk türü
    @Bean
    Queue notificationQueue() {
        return QueueBuilder.durable(NOTIFICATION_QUEUE).quorum().build();
    }

    // Dağıtım kuralı: order.* etiketli her mesaj bildirim kuyruğuna
    @Bean
    Binding notificationBinding(Queue notificationQueue, TopicExchange orderExchange) {
        return BindingBuilder.bind(notificationQueue).to(orderExchange).with(ALL_ORDER_EVENTS);
    }

    // Kuyruktan gelen HER mesajda, @RabbitListener metodu çağrılmadan önce requestId'yi log'a koyar.
    // Spring Boot bu bean'i bulup bütün @RabbitListener'lara uygular: ileride yazacağımız e-posta consumer'ı da hazır alır.
    //
    // Neden consumer metodunun içinde değil? Metot hata verirse hatayı log'a metot bittikten SONRA Spring yazar.
    // MDC'yi metodun içinde doldurup finally'de silseydik en çok ihtiyacımız olan satır, hata satırı, numarasız kalırdı.
    @Bean
    ContainerCustomizer<SimpleMessageListenerContainer> requestIdCustomizer() {
        return container -> container.setAfterReceivePostProcessors(RabbitMqConfig::copyRequestIdToMdc);
    }

    // Thread tekrar kullanılır. Numarası olmayan mesajda remove şart: yoksa log'da önceki mesajın numarası görünür
    private static Message copyRequestIdToMdc(Message mesaj) {
        if (mesaj.getMessageProperties().getHeader(RequestIdFilter.HEADER) instanceof String requestId) {
            MDC.put(RequestIdFilter.MDC_KEY, requestId);
        } else {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
        return mesaj;
    }
}