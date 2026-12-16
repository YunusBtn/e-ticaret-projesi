package com.yunus.service;

import com.yunus.dto.product.ProductRequest;
import com.yunus.entity.Product;
import com.yunus.repository.ProductRepository;
import com.yunus.support.PostgreTestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

//  Redis YOKKEN uygulama nasıl davranıyor?
// - Postgres gerçek (Testcontainers), Redis container'ı BİLEREK yok.
// - Redis adresi kimsenin dinlemediği porta (1) yönlendiriliyor → her Redis çağrısı hata verir.
// AbstractIntegrationTest'ten TÜREMİYOR: o, Redis container'ını da açardı.
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgreTestcontainersConfig.class)
@TestPropertySource(properties = {
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=1"
})
@DisplayName("Ürün önbelleği: Redis yokken uygulama çalışmaya devam eder")
class ProductCacheRedisDownTest {

    @Autowired
    ProductService productService;            // önbellek anotasyonlu gerçek bean (proxy)

    @Autowired
    ProductRepository productRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;  // kodla transaction açmak için (OrderServiceImpl'in dış transaction'ını taklit)

    private Long urunId;

    @BeforeEach
    void urunOlustur() {
        urunId = productRepository.save(Product.builder()
                .name("Kalem")
                .description("Mavi tükenmez kalem")
                .price(new BigDecimal("12.50"))
                .stockQuantity(10)
                .build()).getId();
    }

    @AfterEach
    void temizle() {
        jdbcTemplate.update("DELETE FROM trendyol.products WHERE id = ?", urunId);
    }

    @Test
    @DisplayName("(a) okuma: Redis yokken ürün detayı DB'den gelir (500 değil)")
    void okuma_redisYokken_dbdenGelir() {
        assertThat(productService.getProductById(urunId).name()).isEqualTo("Kalem");
    }

    @Test
    @DisplayName("(b) güncelleme: Redis yokken başarılı olur ve DB güncellenir (silme hatası çağırana sızmaz)")
    void guncelleme_redisYokken_basarili() {
        ProductRequest istek = new ProductRequest();
        istek.setName("Kalem Pro");
        istek.setDescription("Mavi tükenmez kalem");
        istek.setPrice(new BigDecimal("15.00"));
        istek.setStockQuantity(10);
        istek.setVersion(productRepository.findById(urunId).orElseThrow().getVersion());

        assertThatCode(() -> productService.updateProduct(urunId, istek))
                .doesNotThrowAnyException();

        assertThat(productRepository.findById(urunId).orElseThrow().getName()).isEqualTo("Kalem Pro");
    }

    @Test
    @DisplayName("(c) sipariş gibi DIŞ bir transaction içinde stok düşürme: commit sonrası silme hatası sızmaz")
    void disTransactionIcinde_stokDusurme_basarili() {
        // OrderServiceImpl.createOrder @Transactional içinden productService.decreaseStockAndGetProduct çağırıyor.
        // Aynısını burada TransactionTemplate ile yapıyoruz: silme, DIŞ transaction'ın commit'inden sonraya ertelenir.
        assertThatCode(() -> transactionTemplate.executeWithoutResult(
                durum -> productService.decreaseStockAndGetProduct(urunId, 3)))
                .doesNotThrowAnyException();

        assertThat(productRepository.findById(urunId).orElseThrow().getStockQuantity()).isEqualTo(7);
    }
}