package com.yunus.integration;

import com.yunus.config.RequestIdFilter;
import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.OrderStatus;
import com.yunus.enums.Role;
import com.yunus.event.OrderEvent;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.OrderRepository;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.OrderService;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Outbox: sipariş olayları siparişle aynı transaction'da yazılır (gerçek PostgreSQL)")
class OutboxYazmaTest extends AbstractIntegrationTest {

    @Autowired OrderService orderService;
    @Autowired OrderRepository orderRepository;
    @Autowired ProductRepository productRepository;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TransactionTemplate transactionTemplate;   // testte kodla transaction açmak için
    @Autowired ApplicationEventPublisher eventPublisher;

    private User musteri;
    private UserPrincipal principal;
    private Long urunId;

    @BeforeEach
    void hazirla() {
        String ek = UUID.randomUUID().toString().substring(0, 8);
        musteri = userRepository.save(User.builder()
                .username("outbox-" + ek)
                .email("outbox-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
        principal = new UserPrincipal(musteri);
        urunId = productRepository.save(Product.builder()
                .name("Kulaklık")
                .description("Outbox testi")
                .price(BigDecimal.TEN)
                .stockQuantity(100)
                .build()).getId();
    }

    private OrderRequest istek() {
        OrderItemRequest kalem = new OrderItemRequest();
        kalem.setProductId(urunId);
        kalem.setQuantity(3);                       // 3 x 10 = 30
        OrderRequest istek = new OrderRequest();
        istek.setItems(List.of(kalem));
        return istek;
    }

    private Long siparisVer() {
        return orderService.createOrder(istek(), principal).getId();
    }

    /** Bu siparişin outbox'taki olay türleri, yazılma sırasıyla. Testler aynı tabloyu paylaştığı için orderId ile süzülür. */
    private List<String> olayTurleri(Long siparisId) {
        return jdbcTemplate.queryForList("""
                select event_type from trendyol.outbox_events
                where payload -> 'data' ->> 'orderId' = ?
                order by id
                """, String.class, String.valueOf(siparisId));
    }

    private String requestId(Long siparisId) {
        return jdbcTemplate.queryForObject("""
                select request_id from trendyol.outbox_events
                where payload -> 'data' ->> 'orderId' = ?
                """, String.class, String.valueOf(siparisId));
    }

    private String iptalNedeni(Long siparisId) {
        return jdbcTemplate.queryForObject("""
                select payload -> 'data' ->> 'reason' from trendyol.outbox_events
                where event_type = 'order.cancelled' and payload -> 'data' ->> 'orderId' = ?
                """, String.class, String.valueOf(siparisId));
    }

    @Test
    @DisplayName("yaşam döngüsü: oluştu → ödendi → kargolandı → teslim edildi; her adım bir outbox satırı")
    void yasamDongusu_herAdimBirSatir() {
        Long id = siparisVer();
        orderService.markAsPaid(id);
        orderService.updateOrderStatus(id, OrderStatus.SHIPPED);
        orderService.updateOrderStatus(id, OrderStatus.DELIVERED);

        assertThat(olayTurleri(id)).containsExactly(
                OrderEvent.CREATED, OrderEvent.PAID, OrderEvent.SHIPPED, OrderEvent.DELIVERED);
    }

    @Test
    @DisplayName("iptal nedeni ayrılır: müşteri iptali CUSTOMER, 30 dk zaman aşımı TIMEOUT")
    void iptalNedeni_ayrilir() {
        Long musteriIptali = siparisVer();
        orderService.cancelOrder(musteriIptali, principal);

        Long zamanAsimi = siparisVer();
        orderService.cancelExpiredOrder(zamanAsimi);

        assertThat(iptalNedeni(musteriIptali)).isEqualTo("CUSTOMER");
        assertThat(iptalNedeni(zamanAsimi)).isEqualTo("TIMEOUT");
    }

    @Test
    @DisplayName("mesaj zarfı sözleşmeye uyar: eventId, eventType, version, occurredAt (UTC), data")
    void zarf_sozlesmeyeUyar() {
        Long id = siparisVer();

        Map<String, Object> satir = jdbcTemplate.queryForMap("""
                select event_id::text                      as kolon_event_id,
                       payload ->> 'eventId'               as event_id,
                       payload ->> 'eventType'             as event_type,
                       payload ->> 'version'               as version,
                       payload ->> 'occurredAt'            as occurred_at,
                       payload -> 'data' ->> 'userId'      as user_id,
                       payload -> 'data' ->> 'totalPrice'  as total_price,
                       published_at
                from trendyol.outbox_events
                where event_type = 'order.created' and payload -> 'data' ->> 'orderId' = ?
                """, String.valueOf(id));

        assertThat(satir.get("event_id")).isEqualTo(satir.get("kolon_event_id"));   // kolon ve JSON aynı kimlik
        assertThat(satir.get("event_type")).isEqualTo(OrderEvent.CREATED);
        assertThat(satir.get("version")).isEqualTo("1");
        assertThat((String) satir.get("occurred_at"))
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z");   // ISO-8601, sonu Z (UTC)
        assertThat(satir.get("user_id")).isEqualTo(String.valueOf(musteri.getId()));
        assertThat(new BigDecimal((String) satir.get("total_price"))).isEqualByComparingTo("30");
        assertThat(satir.get("published_at")).isNull();                               // henüz gönderilmedi
    }

    @Test
    @DisplayName("isteğin requestId'si outbox satırına yazılır; istek yoksa (zamanlanmış iş) boş kalır")
    void requestId_satiraYazilir() {
        Long istekten;
        // RequestIdFilter'ın gerçek istekte yaptığını taklit ediyoruz
        MDC.put(RequestIdFilter.MDC_KEY, "a1b2c3d4");
        try {
            istekten = siparisVer();
        } finally {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
        Long isteksiz = siparisVer();

        assertThat(requestId(istekten)).isEqualTo("a1b2c3d4");
        assertThat(requestId(isteksiz)).isNull();
    }

    @Test
    @DisplayName("transaction geri alınırsa outbox satırı da geri alınır: hayalet mesaj yok")
    void geriAlinirsa_outboxSatiriDaGeriAlinir() {
        Long id = siparisVer();

        // Ödeme ile dış transaction'ı taklit ediyoruz: markAsPaid ona katılır, sonra hepsi geri alınır
        transactionTemplate.executeWithoutResult(durum -> {
            orderService.markAsPaid(id);
            durum.setRollbackOnly();
        });

        assertThat(orderRepository.findById(id).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(olayTurleri(id)).containsExactly(OrderEvent.CREATED);              // order.paid YOK
    }

    @Test
    @DisplayName("transaction dışında yayınlanan olay sessizce kaybolmaz: MANDATORY hata verir")
    void transactionYoksa_hataVerir() {
        // @EventListener ya da @Transactional(MANDATORY) unutulursa bu test kırmızı olur
        assertThatThrownBy(() -> eventPublisher.publishEvent(new OrderEvent.Shipped(1L, 1L)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("aynı Idempotency-Key ile tekrar gelen istek ikinci olay üretmez")
    void idempotencyTekrari_ikinciOlayUretmez() {
        String anahtar = UUID.randomUUID().toString();

        Long ilk = orderService.createOrder(istek(), principal, anahtar).getId();
        Long tekrar = orderService.createOrder(istek(), principal, anahtar).getId();

        assertThat(tekrar).isEqualTo(ilk);
        assertThat(olayTurleri(ilk)).containsExactly(OrderEvent.CREATED);
    }
}