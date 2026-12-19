package com.yunus.integration;

import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.job.IdempotencyCleanupJob;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.IdempotencyKeyRepository;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.IdempotencyService;
import com.yunus.service.OrderService;
import com.yunus.service.ProductService;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Sipariş idempotency (gerçek PostgreSQL)")
class SiparisIdempotencyTest extends AbstractIntegrationTest {

    @Autowired OrderService orderService;
    @Autowired ProductService productService;
    @Autowired IdempotencyService idempotencyService;
    @Autowired IdempotencyKeyRepository idempotencyKeyRepository;
    @Autowired ProductRepository productRepository;
    @Autowired UserRepository userRepository;

    private UserPrincipal musteri;
    private Long urunId;
    private String anahtar;

    @BeforeEach
    void hazirla() {
        anahtar = UUID.randomUUID().toString();
        String ek = anahtar.substring(0, 8);
        musteri = new UserPrincipal(userRepository.save(User.builder()
                .username("idem-" + ek)
                .email("idem-" + ek + "@test.invalid")
                .role(Role.USER)
                .build()));
        urunId = productRepository.save(Product.builder()
                .name("Telefon")
                .description("Idempotency testi")
                .price(BigDecimal.TEN)
                .stockQuantity(10)
                .build()).getId();
    }

    private Long siparisVer(int adet) {
        OrderItemRequest kalem = new OrderItemRequest();
        kalem.setProductId(urunId);
        kalem.setQuantity(adet);
        OrderRequest istek = new OrderRequest();
        istek.setItems(List.of(kalem));
        return orderService.createOrder(istek, musteri, anahtar).getId();
    }

    private int stok() {
        return productRepository.findById(urunId).orElseThrow().getStockQuantity();
    }

    @Test
    @DisplayName("aynı anahtar iki kez: tek sipariş, stok bir kez düşer")
    void ayniAnahtar_tekSiparis() {
        Long ilk = siparisVer(2);
        Long tekrar = siparisVer(2);

        assertThat(tekrar).isEqualTo(ilk);
        assertThat(stok()).isEqualTo(8);
    }

    @Test
    @DisplayName("aynı anahtar, farklı içerik: IDEMPOTENCY_KEY_REUSED, stok değişmez")
    void farkliIcerik_hata() {
        siparisVer(2);

        assertThatThrownBy(() -> siparisVer(3))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.IDEMPOTENCY_KEY_REUSED));
        assertThat(stok()).isEqualTo(8);
    }

    @Test
    @Timeout(30)
    @DisplayName("aynı anahtarla iki eşzamanlı istek: ikisi de aynı siparişi alır")
    void eszamanli_tekSiparis() throws Exception {
        CyclicBarrier baslangic = new CyclicBarrier(2);
        ExecutorService havuz = Executors.newFixedThreadPool(2);
        try {
            Future<Long> birinci = havuz.submit(() -> {
                baslangic.await();
                return siparisVer(2);
            });
            Future<Long> ikinci = havuz.submit(() -> {
                baslangic.await();
                return siparisVer(2);
            });

            assertThat(birinci.get(20, TimeUnit.SECONDS)).isEqualTo(ikinci.get(20, TimeUnit.SECONDS));
        } finally {
            havuz.shutdownNow();
        }
        assertThat(stok()).isEqualTo(8);
    }

    @Test
    @DisplayName("sipariş hata verirse anahtar da geri alınır: aynı anahtarla tekrar denenebilir")
    void hataliSiparis_anahtarSerbestKalir() {
        assertThatThrownBy(() -> siparisVer(11))          // stok 10, yetmez
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INSUFFICIENT_STOCK));

        productService.increaseStock(urunId, 5);          // stok 15 oldu
        assertThat(siparisVer(11)).isNotNull();
        assertThat(stok()).isEqualTo(4);
    }

    @Test
    @DisplayName("temizlik: 24 saatten eski anahtar silinir, yenisi kalır; iş zamanlanmış")
    void temizlik() throws NoSuchMethodException {
        siparisVer(1);

        temizligiCalistir(23);
        assertThat(anahtarVar()).isTrue();

        temizligiCalistir(25);
        assertThat(anahtarVar()).isFalse();

        assertThat(IdempotencyCleanupJob.class.getMethod("deleteOldKeys")
                .isAnnotationPresent(Scheduled.class)).isTrue();
    }

    private void temizligiCalistir(int saatSonra) {
        Clock ileriSaat = Clock.offset(Clock.systemDefaultZone(), Duration.ofHours(saatSonra));
        new IdempotencyCleanupJob(idempotencyService, ileriSaat).deleteOldKeys();
    }

    private boolean anahtarVar() {
        return idempotencyKeyRepository.findByUserIdAndIdempotencyKey(musteri.getId(), anahtar).isPresent();
    }
}