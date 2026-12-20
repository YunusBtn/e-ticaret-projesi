package com.yunus.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// RabbitMQ'daki exchange, kuyruk ve binding tanımları.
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
}