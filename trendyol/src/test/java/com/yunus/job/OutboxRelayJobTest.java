package com.yunus.job;

import com.yunus.outbox.OutboxRelay;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("OutboxRelayJob")
class OutboxRelayJobTest {

    @Mock OutboxRelay outboxRelay;
    @InjectMocks OutboxRelayJob job;

    @Test
    @DisplayName("tur tam doluysa beklemeden devam eder, dolmayınca durur")
    void doluTurdaDevamEder() {
        when(outboxRelay.publishBatch()).thenReturn(OutboxRelay.BATCH_SIZE, 3);

        job.publishPending();

        verify(outboxRelay, times(2)).publishBatch();
    }

    @Test
    @DisplayName("@Scheduled var: unutulursa hiçbir mesaj gitmezdi")
    void scheduledUnutulmadi() throws NoSuchMethodException {
        Scheduled anotasyon = OutboxRelayJob.class.getMethod("publishPending").getAnnotation(Scheduled.class);

        assertThat(anotasyon).isNotNull();
        assertThat(anotasyon.fixedDelayString()).isEqualTo("${app.outbox.relay-interval}");
    }
}