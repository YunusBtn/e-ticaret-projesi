package com.yunus.integration;

import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.ProductRepository;
import com.yunus.repository.UserRepository;
import com.yunus.service.OrderService;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Eşzamanlı siparişler (gerçek PostgreSQL)")
class EsZamanliSiparisTest extends AbstractIntegrationTest {

    private static final int TUR = 10;
    private static final int BASLANGIC_STOGU = 100;

    @Autowired OrderService orderService;
    @Autowired UserRepository userRepository;
    @Autowired ProductRepository productRepository;

    @Test
    @Timeout(60)
    @DisplayName("aynı iki ürün ters sırayla sipariş edilince deadlock olmaz, stok doğru kalır")
    void tersSiraliSiparisler_deadlockOlmaz() throws Exception {
        UserPrincipal musteri = new UserPrincipal(kullaniciKaydet());
        Long a = urunKaydet();
        Long b = urunKaydet();
        int basarili = 0;

        ExecutorService havuz = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < TUR; i++) {
                CyclicBarrier baslangic = new CyclicBarrier(2);   // iki thread de hazır olunca aynı anda başlat
                Future<Boolean> ayse = havuz.submit(() -> siparisVer(baslangic, musteri, a, b));
                Future<Boolean> mehmet = havuz.submit(() -> siparisVer(baslangic, musteri, b, a));
                basarili += ayse.get(20, TimeUnit.SECONDS) ? 1 : 0;
                basarili += mehmet.get(20, TimeUnit.SECONDS) ? 1 : 0;
            }
        } finally {
            havuz.shutdownNow();
        }

        // her turda en az biri başarılı; stok tam başarılı sipariş kadar düşmüş
        assertThat(basarili).isGreaterThanOrEqualTo(TUR);
        assertThat(stok(a)).isEqualTo(BASLANGIC_STOGU - basarili);
        assertThat(stok(b)).isEqualTo(BASLANGIC_STOGU - basarili);
    }

    private boolean siparisVer(CyclicBarrier baslangic, UserPrincipal musteri, Long ilk, Long ikinci) throws Exception {
        baslangic.await();
        OrderRequest istek = new OrderRequest();
        istek.setItems(List.of(kalem(ilk), kalem(ikinci)));
        try {
            orderService.createOrder(istek, musteri);
            return true;
        } catch (OptimisticLockingFailureException e) {
            return false;   // @Version çakışması beklenen durum; deadlock ise yakalanmaz ve testi kırar
        }
    }

    private static OrderItemRequest kalem(Long urunId) {
        OrderItemRequest kalem = new OrderItemRequest();
        kalem.setProductId(urunId);
        kalem.setQuantity(1);
        return kalem;
    }

    private int stok(Long urunId) {
        return productRepository.findById(urunId).orElseThrow().getStockQuantity();
    }

    private User kullaniciKaydet() {
        String ek = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder()
                .username("eszamanli-" + ek)
                .email("eszamanli-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
    }

    private Long urunKaydet() {
        return productRepository.save(Product.builder()
                .name("Eşzamanlı ürün")
                .description("Deadlock testi")
                .price(BigDecimal.TEN)
                .stockQuantity(BASLANGIC_STOGU)
                .build()).getId();
    }
}