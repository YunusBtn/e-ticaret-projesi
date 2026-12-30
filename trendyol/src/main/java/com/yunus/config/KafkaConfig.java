package com.yunus.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import tools.jackson.core.JacksonException;

import java.time.Duration;

/**
 * NE İŞE YARAR? Kafka'daki topic'leri (olayların yazıldığı defterler) ve bir olay hata alınca ne yapılacağını tanımlar.
 * <p>
 * HANGİ SORUN? Topic'i elle açmak unutulurdu. Hata yönetimi yazılmazsa Spring olayı hiç beklemeden 9 kez daha dener,
 * sonra atlar: kısa bir veritabanı kesintisinde olaylar sessizce kaçardı.
 * <p>
 * BAĞLANTILARI: KafkaOutboxRelay topic'e yazar, OrderHistoryConsumer okur. İşlenemeyen olay DLT'ye gider,
 * DeadLetterTopicConsumer uyarır. RabbitMqConfig'in Kafka'daki eşi.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    public static final String ORDER_EVENTS_TOPIC = "trendyol.order-events";

    // DLT (dead letter topic): işlenemeyen olaylar. Adı biz seçmedik, DeadLetterPublishingRecoverer "-dlt" ekler
    public static final String ORDER_EVENTS_DLT = ORDER_EVENTS_TOPIC + "-dlt";

    // DİKKAT: sonradan artırılırsa aynı sipariş başka parçaya düşmeye başlar, eski ve yeni olaylarının sırası karışabilir
    private static final int PARTITIONS = 3;

    @Bean
    NewTopic orderEventsTopic() {
        return TopicBuilder.name(ORDER_EVENTS_TOPIC)
                .partitions(PARTITIONS)   // aynı grupta en fazla 3 consumer paralel çalışabilir
                .replicas(1)              // verinin kaç broker'da duracağı. Tek broker'ımız var; canlıda 3 olur
                .build();
    }

    // Partition sayısı aynı olmalı: hatalı olay, geldiği partition'ın numarasıyla buraya yazılır
    @Bean
    NewTopic orderEventsDeadLetterTopic() {
        return TopicBuilder.name(ORDER_EVENTS_DLT)
                .partitions(PARTITIONS)
                .replicas(1)
                .build();
    }

    // Bütün @KafkaListener'ların ortak hata davranışı: Spring Boot bu bean'i görünce kendisi kullanır.
    // RabbitMQ'da beklemeyi ve DLQ'yu kuyruğun ayarları yapıyordu, Kafka'da uygulama yapar
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate,
                                          @Value("${app.kafka.max-retries}") int maxRetries,
                                          @Value("${app.kafka.retry-delay}") Duration retryDelay) {
        // 1, 2, 4 saniye. Kısa, çünkü beklerken aynı partition'daki diğer olaylar da bekler
        ExponentialBackOffWithMaxRetries bekleme = new ExponentialBackOffWithMaxRetries(maxRetries);
        bekleme.setInitialInterval(retryDelay.toMillis());
        bekleme.setMultiplier(2);

        // Denemeler bitince olayı DLT'ye yazar. Verilmezse olay sadece log'lanıp atlanır
        DefaultErrorHandler errorHandler =
                new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafkaTemplate), bekleme);

        // Bozuk JSON ya da eksik alan beklemekle düzelmez: hiç denemeden DLT'ye
        errorHandler.addNotRetryableExceptions(JacksonException.class, IllegalArgumentException.class);
        return errorHandler;
    }
}