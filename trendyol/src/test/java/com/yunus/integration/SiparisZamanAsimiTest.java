package com.yunus.integration;

import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.OrderStatus;
import com.yunus.enums.Role;
import com.yunus.job.OrderTimeoutJob;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.OrderRepository;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.OrderService;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Sipariş zaman aşımı (gerçek PostgreSQL)")
class SiparisZamanAsimiTest extends AbstractIntegrationTest {

    @Autowired OrderService orderService;
    @Autowired OrderRepository orderRepository;
    @Autowired ProductRepository productRepository;
    @Autowired UserRepository userRepository;

    private Long urunId;
    private Long siparisId;

    @BeforeEach
    void siparisVer() {
        String ek = UUID.randomUUID().toString().substring(0, 8);
        User musteri = userRepository.save(User.builder()
                .username("zaman-" + ek)
                .email("zaman-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
        urunId = productRepository.save(Product.builder()
                .name("Telefon")
                .description("Zaman aşımı testi")
                .price(BigDecimal.TEN)
                .stockQuantity(10)
                .build()).getId();

        OrderItemRequest kalem = new OrderItemRequest();
        kalem.setProductId(urunId);
        kalem.setQuantity(3);
        OrderRequest istek = new OrderRequest();
        istek.setItems(List.of(kalem));
        siparisId = orderService.createOrder(istek, new UserPrincipal(musteri)).getId();   // stok 10 → 7
    }

    /** İşi, saat siparişten bu kadar dakika sonraymış gibi çalıştırır (zaman aşımı 30 dk). */
    private void isiCalistir(int dakikaSonra) {
        Clock ileriSaat = Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(dakikaSonra));
        new OrderTimeoutJob(orderRepository, orderService, ileriSaat, Duration.ofMinutes(30))
                .cancelExpiredOrders();
    }

    private OrderStatus durum() {
        return orderRepository.findById(siparisId).orElseThrow().getStatus();
    }

    private int stok() {
        return productRepository.findById(urunId).orElseThrow().getStockQuantity();
    }

    @Test
    @DisplayName("31 dk ödenmeyen sipariş iptal edilir; iş ikinci kez çalışsa da stok bir kez iade edilir")
    void suresiDolan_iptalEdilir_stokBirKezIadeEdilir() {
        isiCalistir(31);
        isiCalistir(31);

        assertThat(durum()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stok()).isEqualTo(10);
    }

    @Test
    @DisplayName("29 dk'lık sipariş iptal edilmez")
    void suresiDolmayan_iptalEdilmez() {
        isiCalistir(29);

        assertThat(durum()).isEqualTo(OrderStatus.PENDING);
        assertThat(stok()).isEqualTo(7);
    }

    @Test
    @DisplayName("ödenmiş sipariş süresi geçse de iptal edilmez")
    void odenmis_iptalEdilmez() {
        orderService.markAsPaid(siparisId);

        isiCalistir(31);

        assertThat(durum()).isEqualTo(OrderStatus.PAID);
        assertThat(stok()).isEqualTo(7);
    }
}