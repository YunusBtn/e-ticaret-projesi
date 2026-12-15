package com.yunus.service;

import com.yunus.dto.product.ProductRequest;
import com.yunus.dto.product.ProductResponse;
import com.yunus.entity.Product;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.repository.ProductRepository;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Ürün önbelleği (gerçek Redis + PostgreSQL)")
class ProductCacheTest extends AbstractIntegrationTest {

    @Autowired
    ProductService productService;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    StringRedisTemplate redisTemplate;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private Long urunId;

    @BeforeEach
    void urunOlustur() {
        Product urun = productRepository.save(Product.builder()
                .name("Kalem")
                .description("Mavi tükenmez kalem")
                .price(new BigDecimal("12.50"))
                .stockQuantity(10)
                .build());
        urunId = urun.getId();
    }

    @AfterEach
    void temizle() {
        redisTemplate.delete(anahtar(urunId));
        jdbcTemplate.update("DELETE FROM trendyol.products WHERE id = ?", urunId);
    }

    private static String anahtar(Long id) {
        return "cache:products::" + id;
    }

    @Test
    @DisplayName("ilk okuma önbelleğe okunaklı JSON olarak, 10 dk TTL ile yazılır (sınıf adı gömülmez)")
    void ilkOkuma_onbellegeJsonOlarakYazar() {
        productService.getProductById(urunId);

        String json = redisTemplate.opsForValue().get(anahtar(urunId));
        assertThat(json)
                .contains("\"name\":\"Kalem\"")
                .doesNotContain("@class");
        assertThat(redisTemplate.getExpire(anahtar(urunId))).isBetween(590L, 600L);
    }

    @Test
    @DisplayName("ikinci okuma DB'ye gitmez: DB elle değişse bile önbellekteki değer döner")
    void ikinciOkuma_dbyeGitmez() {
        assertThat(productService.getProductById(urunId).name()).isEqualTo("Kalem");

        jdbcTemplate.update("UPDATE trendyol.products SET name = ? WHERE id = ?", "Silgi", urunId);

        assertThat(productService.getProductById(urunId).name()).isEqualTo("Kalem");
    }

    @Test
    @DisplayName("güncelleme önbelleği siler: sonraki okuma yeni adı ve YENİ version'ı getirir")
    void guncelleme_onbellegiSiler() {
        ProductResponse ilk = productService.getProductById(urunId);

        ProductRequest istek = new ProductRequest();
        istek.setName("Kalem Pro");
        istek.setDescription("Mavi tükenmez kalem");
        istek.setPrice(new BigDecimal("15.00"));
        istek.setStockQuantity(10);
        istek.setVersion(ilk.version());
        productService.updateProduct(urunId, istek);

        assertThat(redisTemplate.hasKey(anahtar(urunId))).isFalse();

        ProductResponse yeni = productService.getProductById(urunId);
        assertThat(yeni.name()).isEqualTo("Kalem Pro");
        assertThat(yeni.version()).isGreaterThan(ilk.version());
    }

    @Test
    @DisplayName("sipariş stoğu düşürünce önbellek silinir: gösterilen stok güncel")
    void stokDusunce_onbellekSilinir() {
        assertThat(productService.getProductById(urunId).stockQuantity()).isEqualTo(10);

        productService.decreaseStockAndGetProduct(urunId, 3);

        assertThat(redisTemplate.hasKey(anahtar(urunId))).isFalse();
        assertThat(productService.getProductById(urunId).stockQuantity()).isEqualTo(7);
    }

    @Test
    @DisplayName("silinen ürün önbellekte kalmaz: silmeden sonra 404 (NOT_FOUND)")
    void silme_sonrasi404() {
        productService.getProductById(urunId);
        productService.deleteProduct(urunId);

        assertThatThrownBy(() -> productService.getProductById(urunId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.NOT_FOUND));
    }

    @Test
    @DisplayName("olmayan ürün önbelleğe yazılmaz (exception → hiçbir şey cache'lenmez)")
    void olmayanUrun_onbellegeYazilmaz() {
        Long olmayanId = urunId + 1_000_000;

        assertThatThrownBy(() -> productService.getProductById(olmayanId))
                .isInstanceOf(BusinessException.class);

        assertThat(redisTemplate.hasKey(anahtar(olmayanId))).isFalse();
    }
}