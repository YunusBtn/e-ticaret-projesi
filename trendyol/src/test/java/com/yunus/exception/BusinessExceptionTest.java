package com.yunus.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("BusinessException")
class BusinessExceptionTest {

    @Test
    @DisplayName("detail verilirse mesaj \"<hata mesajı>: <detail>\" biçiminde olur")
    void detailIle_ayracliMesaj() {
        BusinessException hata = new BusinessException(ErrorType.DUPLICATE_ENTRY, "Kullanıcı adı");

        assertThat(hata.getMessage()).isEqualTo("Kayıt zaten mevcut: Kullanıcı adı");
        assertThat(hata.getErrorType()).isEqualTo(ErrorType.DUPLICATE_ENTRY);
    }

    @Test
    @DisplayName("detail'siz kurucu yalnızca hata mesajını kullanır")
    void detailsizKurucu_yalnizcaHataMesaji() {
        BusinessException hata = new BusinessException(ErrorType.DUPLICATE_ENTRY);

        assertThat(hata.getMessage()).isEqualTo("Kayıt zaten mevcut");
    }

    @Test
    @DisplayName("detail boş string ise ayraç eklenmez, yalnızca hata mesajı kullanılır")
    void detailBos_yalnizcaHataMesaji() {
        BusinessException hata = new BusinessException(ErrorType.DUPLICATE_ENTRY, "");

        assertThat(hata.getMessage()).isEqualTo("Kayıt zaten mevcut");
    }
}
