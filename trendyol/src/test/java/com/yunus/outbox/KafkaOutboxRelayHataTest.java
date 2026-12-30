package com.yunus.outbox;

import com.yunus.config.KafkaConfig;
import com.yunus.repository.OutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("KafkaOutboxRelay: Kafka sorun çıkarınca olay kaybolmaz, sıra da bozulmaz")
class KafkaOutboxRelayHataTest {

    @Mock OutboxRepository outboxRepository;
    @Mock KafkaTemplate<String, String> kafkaTemplate;
    private KafkaOutboxRelay relay;

    @BeforeEach
    void ucOlayBekliyor() {
        relay = new KafkaOutboxRelay(outboxRepository, kafkaTemplate, JsonMapper.builder().build());
        when(outboxRepository.findUnpublishedToKafka(anyInt())).thenReturn(List.of(olay(1), olay(2), olay(3)));
    }

    private static OutboxMessage olay(long id) {
        return new OutboxMessage(id, UUID.randomUUID(), "order.paid", "{\"data\":{\"orderId\":" + id + "}}", null);
    }

    @Test
    @DisplayName("ikinci olay gitmezse üçüncü hiç denenmez: öne geçip sırayı bozmasın")
    void gitmeyendeDurur() {
        when(kafkaTemplate.send(eq(KafkaConfig.ORDER_EVENTS_TOPIC), eq("1"), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(kafkaTemplate.send(eq(KafkaConfig.ORDER_EVENTS_TOPIC), eq("2"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("cevap gelmedi")));

        assertThat(relay.publishBatch()).isEqualTo(1);

        verify(outboxRepository).markPublishedToKafka(1);
        verify(outboxRepository, never()).markPublishedToKafka(2);
        verify(kafkaTemplate, never()).send(anyString(), eq("3"), anyString());
    }

    @Test
    @DisplayName("Kafka kapalıysa hiçbir olay işaretlenmez, hepsi tabloda bekler")
    void kafkaKapali_olaylarBekler() {
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenThrow(new KafkaException("kapalı"));

        assertThat(relay.publishBatch()).isZero();

        verify(outboxRepository, never()).markPublishedToKafka(anyLong());
    }
}