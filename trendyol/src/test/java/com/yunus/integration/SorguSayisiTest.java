package com.yunus.integration;

import com.yunus.dto.common.PageResponse;
import com.yunus.dto.order.OrderResponse;
import com.yunus.entity.Notification;
import com.yunus.entity.Order;
import com.yunus.entity.OrderItem;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.entity.UserIdentity;
import com.yunus.enums.NotificationType;
import com.yunus.enums.OrderStatus;
import com.yunus.enums.Role;
import com.yunus.repository.NotificationRepository;
import com.yunus.repository.OrderRepository;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserIdentityRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.OrderService;
import com.yunus.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// N+1 koruması: bir işlemin veritabanına KAÇ sorgu gönderdiğini sayar.
// Biri ileride @EntityGraph'ı ya da batch ayarını kaldırırsa bu testler kırılır.
@DisplayName("Sorgu sayısı (N+1 koruması)")
class SorguSayisiTest extends AbstractIntegrationTest {

    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired OrderService orderService;
    @Autowired UserRepository userRepository;
    @Autowired ProductRepository productRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired UserIdentityRepository userIdentityRepository;

    private Statistics istatistik;   // Hibernate'in sorgu sayacı
    private User kullanici;

    @BeforeEach
    void hazirla() {
        istatistik = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        istatistik.setStatisticsEnabled(true);   // varsayılan kapalı; sadece bu testlerde açıyoruz

        String ek = UUID.randomUUID().toString().substring(0, 8);
        kullanici = userRepository.save(User.builder()
                .username("sorgu-" + ek)
                .email("sorgu-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
    }

    @AfterEach
    void sayaciKapat() {
        istatistik.setStatisticsEnabled(false);
    }

    /** Verilen işi çalıştırır, o sırada veritabanına giden SQL sayısını döner. */
    private long sorguSay(Runnable is) {
        istatistik.clear();                              // sayacı sıfırla
        is.run();
        return istatistik.getPrepareStatementCount();    // hazırlanan SQL sayısı
    }

    private void siparisKaydet() {
        Order siparis = Order.builder()
                .user(kullanici)
                .status(OrderStatus.PENDING)
                .totalPrice(new BigDecimal("20.00"))
                .build();
        for (int i = 0; i < 2; i++) {                    // her siparişte 2 FARKLI ürün
            Product urun = productRepository.save(Product.builder()
                    .name("Sorgu ürünü")
                    .description("Sorgu sayısı testi")
                    .price(BigDecimal.TEN)
                    .stockQuantity(10)
                    .build());
            siparis.getOrderItems().add(OrderItem.builder()
                    .order(siparis)
                    .product(urun)
                    .quantity(1)
                    .unitPrice(BigDecimal.TEN)
                    .build());
        }
        orderRepository.save(siparis);                   // cascade: kalemler de kaydedilir
    }

    @Test
    @DisplayName("sipariş listesi: 10 siparişlik sayfa 4 sorgu (sipariş+kullanıcı, toplam, kalemler, ürünler)")
    void siparisListesi_4Sorgu() {
        for (int i = 0; i < 12; i++) {                   // sayfadan fazla sipariş: toplam sayısı sorgusu da çalışsın
            siparisKaydet();
        }
        PageRequest ilkSayfa = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt"));

        long sorgu = sorguSay(() -> {
            PageResponse<OrderResponse> sayfa = orderService.getOrdersByUser(kullanici.getId(), ilkSayfa);
            assertThat(sayfa.getContent()).hasSize(10);
            assertThat(sayfa.getContent()).allSatisfy(s -> assertThat(s.getItems()).hasSize(2));
        });

        assertThat(sorgu).isEqualTo(4);
    }

    @Test
    @DisplayName("bildirimleri silme: 5 bildirim tek DELETE ile silinir")
    void bildirimSilme_tekSorgu() {
        for (int i = 0; i < 5; i++) {
            notificationRepository.save(Notification.builder()
                    .user(kullanici)
                    .message("Bildirim " + i)
                    .isRead(false)
                    .type(NotificationType.ORDER_CREATED)
                    .build());
        }

        long sorgu = sorguSay(() -> transactionTemplate.executeWithoutResult(
                durum -> notificationRepository.deleteByUserId(kullanici.getId())));

        assertThat(sorgu).isEqualTo(1);
        assertThat(notificationRepository.countByUserIdAndIsReadFalse(kullanici.getId())).isZero();
    }

    @Test
    @DisplayName("kullanıcı kimliklerini silme: 2 kimlik tek DELETE ile silinir")
    void kimlikSilme_tekSorgu() {
        String subject = UUID.randomUUID().toString();
        for (String issuer : new String[]{"https://a.test.invalid", "https://b.test.invalid"}) {
            userIdentityRepository.save(UserIdentity.builder()
                    .user(kullanici)
                    .issuer(issuer)
                    .subject(subject)
                    .build());
        }

        long sorgu = sorguSay(() -> transactionTemplate.executeWithoutResult(
                durum -> userIdentityRepository.deleteByUserId(kullanici.getId())));

        assertThat(sorgu).isEqualTo(1);
        assertThat(userIdentityRepository.findByIssuerAndSubject("https://a.test.invalid", subject)).isEmpty();
    }
}