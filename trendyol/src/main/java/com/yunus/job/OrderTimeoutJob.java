package com.yunus.job;

import com.yunus.repository.OrderRepository;
import com.yunus.service.OrderService;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

// Süresi içinde ödenmeyen siparişleri iptal eder, stoklarını iade eder.
@Component
@Slf4j
public class OrderTimeoutJob {

    // Bir turda en fazla bu kadar sipariş; kalanlar sonraki turda
    private static final int BATCH_SIZE = 100;

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final Clock clock;
    private final Duration paymentTimeout;

    public OrderTimeoutJob(OrderRepository orderRepository,
                           OrderService orderService,
                           Clock clock,
                           @Value("${app.order.payment-timeout}") Duration paymentTimeout) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.clock = clock;
        this.paymentTimeout = paymentTimeout;
    }

    // Burada @Transactional YOK: her sipariş, cancelExpiredOrder'ın kendi transaction'ında iptal edilir
    @Scheduled(fixedDelayString = "${app.order.timeout-check-interval}")
    // Çift iptali @Version zaten önlüyor; kilit, iki kopyanın aynı siparişlerle boşuna çakışmasını önler
    @SchedulerLock(name = "order-timeout", lockAtLeastFor = "${app.order.timeout-check-interval}")
    public void cancelExpiredOrders() {
        LocalDateTime sinir = LocalDateTime.now(clock).minus(paymentTimeout);
        List<Long> ids = orderRepository.findExpiredPendingIds(sinir, PageRequest.of(0, BATCH_SIZE));
        if (ids.isEmpty()) {
            return;
        }

        int iptalEdilen = 0;
        for (Long id : ids) {
            try {
                if (orderService.cancelExpiredOrder(id)) {
                    iptalEdilen++;
                }
            } catch (RuntimeException e) {
                // Örn. tam o anda ödeme geldi (@Version çakışması). Diğer siparişlere devam et;
                // bu sipariş hâlâ PENDING ise sonraki turda yeniden denenir.
                log.warn("Süresi dolan sipariş iptal edilemedi: orderId={}, hata={}", id, e.toString());
            }
        }
        log.info("Ödenmeyen siparişler: bulunan={}, iptal edilen={}", ids.size(), iptalEdilen);
    }
}