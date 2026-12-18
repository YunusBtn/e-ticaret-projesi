package com.yunus.job;

import com.yunus.repository.OrderRepository;
import com.yunus.service.OrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("OrderTimeoutJob")
class OrderTimeoutJobTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    OrderService orderService;

    @Test
    @DisplayName("sınır = şimdi - 30 dk; bir sipariş hata verse de diğerleri iptal edilir")
    void birHataDigerleriniDurdurmaz() {
        // Saat 10:00'da donduruldu → sınır 09:30 olmalı
        Clock saat = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC);
        OrderTimeoutJob is = new OrderTimeoutJob(orderRepository, orderService, saat, Duration.ofMinutes(30));

        when(orderRepository.findExpiredPendingIds(eq(LocalDateTime.of(2026, 12, 19, 9, 30)), any()))
                .thenReturn(List.of(1L, 2L, 3L));
        when(orderService.cancelExpiredOrder(1L)).thenReturn(true);
        when(orderService.cancelExpiredOrder(2L)).thenThrow(new OptimisticLockingFailureException("ödeme geldi"));
        when(orderService.cancelExpiredOrder(3L)).thenReturn(true);

        is.cancelExpiredOrders();

        verify(orderService).cancelExpiredOrder(3L);   // 2 numara hata verdi ama 3 numaraya geçildi
    }
}