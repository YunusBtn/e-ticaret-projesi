package com.yunus.service.impl;

import com.yunus.dto.product.ProductRequest;
import com.yunus.entity.Product;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.mapper.ProductMapper;
import com.yunus.repository.ProductRepository;
import com.yunus.service.ProductServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ProductServiceImpl")
class ProductServiceImplTest {

    private static final Long URUN_ID = 7L;
    private static final Long MEVCUT_SURUM = 3L;
    private static final int MEVCUT_STOK = 10;

    @Mock
    ProductRepository productRepository;

    @Mock
    ProductMapper productMapper;

    @InjectMocks
    ProductServiceImpl productService;

    private static Product mevcutUrun() {
        return Product.builder()
                .id(URUN_ID)
                .version(MEVCUT_SURUM)
                .name("Eski ad")
                .description("Eski açıklama")
                .price(new BigDecimal("50.00"))
                .stockQuantity(MEVCUT_STOK)
                .build();
    }

    private static ProductRequest guncellemeIstegi(Long surum) {
        ProductRequest istek = new ProductRequest();
        istek.setName("Yeni ad");
        istek.setDescription("Yeni açıklama");
        istek.setPrice(new BigDecimal("75.50"));
        istek.setStockQuantity(25);
        istek.setVersion(surum);
        return istek;
    }

    @Nested
    @DisplayName("updateProduct()")
    class UpdateProduct {

        @Test
        @DisplayName("sürüm eşleşiyor → alanlar güncellenir, kaydedilir ve dönüştürülür")
        void surumEslesiyor_alanlarGuncellenir() {
            Product urun = mevcutUrun();
            when(productRepository.findByIdAndDeletedAtIsNull(URUN_ID)).thenReturn(Optional.of(urun));
            when(productRepository.save(urun)).thenReturn(urun);

            productService.updateProduct(URUN_ID, guncellemeIstegi(MEVCUT_SURUM));

            assertThat(urun.getName()).isEqualTo("Yeni ad");
            assertThat(urun.getDescription()).isEqualTo("Yeni açıklama");
            assertThat(urun.getPrice()).isEqualByComparingTo("75.50");
            assertThat(urun.getStockQuantity()).isEqualTo(25);
            assertThat(urun.getVersion()).isEqualTo(MEVCUT_SURUM);

            verify(productRepository).save(urun);
            verify(productMapper).toResponse(urun);
        }

        @Test
        @DisplayName("sürüm farklı (bayat veri) → 409 CONCURRENT_UPDATE, kaydedilmez, stok değişmez")
        void surumFarkli_concurrentUpdate() {
            Product urun = mevcutUrun();
            when(productRepository.findByIdAndDeletedAtIsNull(URUN_ID)).thenReturn(Optional.of(urun));

            BusinessException hata = assertThrows(BusinessException.class,
                    () -> productService.updateProduct(URUN_ID, guncellemeIstegi(MEVCUT_SURUM - 1)));
            assertThat(hata.getErrorType()).isEqualTo(ErrorType.CONCURRENT_UPDATE);

            assertThat(urun.getStockQuantity()).isEqualTo(MEVCUT_STOK);
            assertThat(urun.getName()).isEqualTo("Eski ad");
            verify(productRepository, never()).save(any());
            verifyNoInteractions(productMapper);
        }

        @Test
        @DisplayName("sürüm gönderilmemiş → 400 VALIDATION_ERROR, kaydedilmez, stok değişmez")
        void surumNull_validationError() {
            Product urun = mevcutUrun();
            when(productRepository.findByIdAndDeletedAtIsNull(URUN_ID)).thenReturn(Optional.of(urun));

            BusinessException hata = assertThrows(BusinessException.class,
                    () -> productService.updateProduct(URUN_ID, guncellemeIstegi(null)));
            assertThat(hata.getErrorType()).isEqualTo(ErrorType.VALIDATION_ERROR);
            assertThat(hata.getMessage()).isEqualTo("Geçersiz veri: version zorunludur");

            assertThat(urun.getStockQuantity()).isEqualTo(MEVCUT_STOK);
            verify(productRepository, never()).save(any());
            verifyNoInteractions(productMapper);
        }
    }
}
