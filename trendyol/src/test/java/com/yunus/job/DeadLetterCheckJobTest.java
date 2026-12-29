package com.yunus.job;

import com.yunus.config.RabbitMqConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Uyarı sadece gerektiğinde çıksın: boş DLQ için log yazarsak gerçek uyarı gözden kaçar
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
@DisplayName("DeadLetterCheckJob")
class DeadLetterCheckJobTest {

    @Mock AmqpAdmin amqpAdmin;
    private DeadLetterCheckJob job;

    @BeforeEach
    void hazirla() {
        job = new DeadLetterCheckJob(amqpAdmin, List.of(
                new Queue(RabbitMqConfig.NOTIFICATION_QUEUE), new Queue(RabbitMqConfig.NOTIFICATION_DLQ),
                new Queue(RabbitMqConfig.EMAIL_QUEUE), new Queue(RabbitMqConfig.EMAIL_DLQ)));
    }

    @Test
    @DisplayName("DLQ'da mesaj varsa uyarır, boşsa susar, kuyruk henüz yoksa hata vermez")
    void sadeceMesajVarsaUyarir(CapturedOutput log) {
        when(amqpAdmin.getQueueInfo(RabbitMqConfig.NOTIFICATION_DLQ)).thenReturn(
                null,
                new QueueInformation(RabbitMqConfig.NOTIFICATION_DLQ, 0, 0),
                new QueueInformation(RabbitMqConfig.NOTIFICATION_DLQ, 3, 0));

        job.warnIfNotEmpty();
        job.warnIfNotEmpty();
        assertThat(log.getOut()).doesNotContain("DLQ'da");

        job.warnIfNotEmpty();
        assertThat(log.getOut()).contains("DLQ'da işlenemeyen 3 mesaj var: trendyol.notifications.dlq");
    }

    @Test
    @DisplayName("e-posta DLQ'su da izlenir; normal kuyrukta mesaj olması uyarı sebebi değil")
    void butunDlqlaraBakar(CapturedOutput log) {
        when(amqpAdmin.getQueueInfo(RabbitMqConfig.NOTIFICATION_DLQ))
                .thenReturn(new QueueInformation(RabbitMqConfig.NOTIFICATION_DLQ, 0, 0));
        when(amqpAdmin.getQueueInfo(RabbitMqConfig.EMAIL_DLQ))
                .thenReturn(new QueueInformation(RabbitMqConfig.EMAIL_DLQ, 2, 0));

        job.warnIfNotEmpty();

        assertThat(log.getOut()).contains("DLQ'da işlenemeyen 2 mesaj var: trendyol.emails.dlq");
        verify(amqpAdmin, never()).getQueueInfo(RabbitMqConfig.EMAIL_QUEUE);
    }

    @Test
    @DisplayName("@Scheduled var: unutulursa DLQ dolar, kimse duymaz")
    void scheduledUnutulmadi() throws NoSuchMethodException {
        Scheduled anotasyon = DeadLetterCheckJob.class.getMethod("warnIfNotEmpty").getAnnotation(Scheduled.class);

        assertThat(anotasyon).isNotNull();
        assertThat(anotasyon.fixedDelayString()).isEqualTo("${app.messaging.dlq-check-interval}");
    }
}