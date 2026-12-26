package com.yunus.outbox;

import com.yunus.repository.OutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.net.ConnectException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Gerçek RabbitMQ ile üretmesi zor hatalar burada mock ile taklit edilir
@ExtendWith(MockitoExtension.class)
@DisplayName("OutboxRelay: RabbitMQ sorun çıkarınca mesaj kaybolmaz")
class OutboxRelayHataTest {

    @Mock OutboxRepository outboxRepository;
    @Mock RabbitTemplate rabbitTemplate;
    @InjectMocks OutboxRelay outboxRelay;

    @BeforeEach
    void ikiMesajBekliyor() {
        when(outboxRepository.lockUnpublished(anyInt())).thenReturn(List.of(
                new OutboxMessage(1L, UUID.randomUUID(), "order.created", "{}", null),
                new OutboxMessage(2L, UUID.randomUUID(), "order.paid", "{}", null)));
    }

    @Test
    @DisplayName("RabbitMQ kapalıysa hiçbir mesaj işaretlenmez, hepsi tabloda bekler")
    void rabbitKapali_mesajlarBekler() {
        when(rabbitTemplate.invoke(any())).thenThrow(new AmqpConnectException(new ConnectException("kapalı")));

        assertThat(outboxRelay.publishBatch()).isZero();

        verify(outboxRepository, never()).markPublished(anyLong());
    }

    @Test
    @DisplayName("yalnızca onaylanan mesaj işaretlenir; reddedilen (nack) bekler")
    void sadeceOnaylananIsaretlenir() {
        // invoke, kendisine verilen kodu aynı mock üzerinde çalıştırsın
        when(rabbitTemplate.invoke(any())).thenAnswer(cagri ->
                cagri.<RabbitOperations.OperationsCallback<?>>getArgument(0).doInRabbit(rabbitTemplate));
        // RabbitMQ yalnızca order.paid'i kabul ediyor
        doAnswer(cagri -> {
            boolean kabul = "order.paid".equals(cagri.getArgument(1));
            CorrelationData takip = cagri.getArgument(3);
            takip.getFuture().complete(new CorrelationData.Confirm(kabul, null));
            return null;
        }).when(rabbitTemplate).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));

        assertThat(outboxRelay.publishBatch()).isEqualTo(1);

        verify(outboxRepository).markPublished(2L);
        verify(outboxRepository, never()).markPublished(1L);
    }
}