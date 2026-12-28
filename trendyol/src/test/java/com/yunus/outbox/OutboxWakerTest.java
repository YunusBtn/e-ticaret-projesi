package com.yunus.outbox;

import com.yunus.event.OrderEvent;
import com.yunus.job.OutboxRelayJob;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

// Docker istemez: veritabanı yerine commit/rollback'i taklit eden boş bir transaction yöneticisi kullanıyoruz.
// Sınanan şey veritabanı değil, "uyandırma doğru anda ve doğru thread'de mi?"
@SpringJUnitConfig(OutboxWakerTest.Ayar.class)
@DisplayName("OutboxWaker: commit'ten sonra uyandırır, kullanıcıyı bekletmez")
class OutboxWakerTest {

    private static final OrderEvent OLAY = new OrderEvent.Shipped(1L, 1L);

    private static final AtomicBoolean commitBitti = new AtomicBoolean();

    @MockitoBean OutboxRelayJob relayJob;
    @Autowired ApplicationEventPublisher eventPublisher;
    @Autowired PlatformTransactionManager transactionManager;

    private void transactionIcinde(Runnable is) {
        new TransactionTemplate(transactionManager).executeWithoutResult(durum -> is.run());
    }

    @Test
    @DisplayName("commit bitmeden uyandırmaz: erken uyanan relay satırı göremez")
    void commitSonrasiUyandirir() throws Exception {
        commitBitti.set(false);
        CompletableFuture<Boolean> uyandigindaCommitBitmisti = new CompletableFuture<>();
        doAnswer(cagri -> {
            uyandigindaCommitBitmisti.complete(commitBitti.get());
            return null;
        }).when(relayJob).publishPending();

        transactionIcinde(() -> eventPublisher.publishEvent(OLAY));   // sahte commit 200 ms sürüyor

        assertThat(uyandigindaCommitBitmisti.get(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("rollback olursa uyandırmaz: gönderilecek bir şey yok")
    void rollbackteUyandirmaz() {
        new TransactionTemplate(transactionManager).executeWithoutResult(durum -> {
            eventPublisher.publishEvent(OLAY);
            durum.setRollbackOnly();
        });

        verify(relayJob, after(300).never()).publishPending();
    }

    @Test
    @DisplayName("gönderim uzun sürse de kullanıcı beklemez; o sırada gelen 50 sipariş tek uyandırmada toplanır")
    void kullaniciBeklemez_uyandirmalarToplanir() throws InterruptedException {
        CountDownLatch basladi = new CountDownLatch(1);
        CountDownLatch bitebilir = new CountDownLatch(1);
        doAnswer(cagri -> {
            basladi.countDown();
            bitebilir.await(5, TimeUnit.SECONDS);   // RabbitMQ yavaş
            return null;
        }).when(relayJob).publishPending();

        // Gönderim kullanıcının thread'inde olsaydı bu satır 5 saniye takılırdı
        long baslangic = System.nanoTime();
        transactionIcinde(() -> eventPublisher.publishEvent(OLAY));
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - baslangic)).isLessThan(2_000);
        assertThat(basladi.await(2, TimeUnit.SECONDS)).isTrue();

        transactionIcinde(() -> {
            for (int i = 0; i < 50; i++) {
                eventPublisher.publishEvent(OLAY);
            }
        });
        bitebilir.countDown();
        // 51 değil 2: biri çalışıyordu, biri sıradaydı
        verify(relayJob, after(500).times(2)).publishPending();
    }

    @Test
    @DisplayName("bir gönderim hata verse de sonraki sipariş yine uyandırır")
    void hataSonrakiniEtkilemez() {
        doThrow(new IllegalStateException("veritabanı yok")).when(relayJob).publishPending();

        transactionIcinde(() -> eventPublisher.publishEvent(OLAY));
        verify(relayJob, timeout(2_000)).publishPending();
        transactionIcinde(() -> eventPublisher.publishEvent(OLAY));
        verify(relayJob, timeout(2_000).times(2)).publishPending();
    }

    @Configuration
    @EnableTransactionManagement   // @TransactionalEventListener'ı çalıştıran parçayı da getirir
    @Import(OutboxWaker.class)
    static class Ayar {

        @Bean
        PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override protected Object doGetTransaction() { return new Object(); }
                @Override protected void doBegin(Object transaction, TransactionDefinition tanim) { }
                @Override protected void doRollback(DefaultTransactionStatus durum) { }

                @Override
                protected void doCommit(DefaultTransactionStatus durum) {
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    commitBitti.set(true);
                }
            };
        }
    }
}