package com.yunus.integration;

import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.repository.UserRepository;
import com.yunus.service.RefreshTokenService;
import com.yunus.service.UserService;
import com.yunus.support.AbstractIntegrationTest;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Gerçek veritabanında kanıtlar (Testcontainers)")
class GercekVeritabaniTest extends AbstractIntegrationTest {

    @Autowired UserRepository userRepository;
    @Autowired UserService userService;
    @Autowired RefreshTokenService refreshTokenService;
    @Autowired JdbcTemplate jdbcTemplate;

    private User kullaniciKaydet() {
        String ek = UUID.randomUUID().toString().substring(0, 8); //fd5g1d5f6
        return userRepository.save(User.builder()
                .username("it-" + ek)
                .email("it-" + ek + "@test.invalid")
                .password("onemsiz-hash")
                .role(Role.USER)
                .build());
    }

    private int aktifTokenSayisi(Long kullaniciId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, kullaniciId);
    }

    @Test
    @DisplayName("1) deleteUser: save() olmadan anonimleştirme veritabanına yazılıyor, soft delete sorguları gizliyor")
    void silme_dirtyChecking_ve_softDelete() {
        User kullanici = kullaniciKaydet();
        Long id = kullanici.getId();
        String eskiAd = kullanici.getUsername();

        userService.deleteUser(id, null);

        User veritabanindaki = userRepository.findById(id).orElseThrow();
        assertThat(veritabanindaki.getUsername()).startsWith("deleted-").isNotEqualTo(eskiAd);
        assertThat(veritabanindaki.getEmail()).endsWith("@deleted.invalid");
        assertThat(veritabanindaki.getDeletedAt()).isNotNull();

        assertThat(userRepository.findByIdAndDeletedAtIsNull(id)).isEmpty();
        assertThat(userRepository.findByUsernameAndDeletedAtIsNull(eskiAd)).isEmpty();

        List<Long> aktifIdler = userRepository.findAllByDeletedAtIsNull(PageRequest.of(0, 1000))
                .map(User::getId)
                .getContent();
        assertThat(aktifIdler).doesNotContain(id);
    }

    @Test
    @DisplayName("2) aynı kullanıcı adıyla ikinci kayıt: unique ihlali save() satırında fırlıyor")
    void ayniKullaniciAdi_saveAnindaHata() {
        User ilk = kullaniciKaydet();

        assertThatThrownBy(() -> userRepository.save(User.builder()
                .username(ilk.getUsername())
                .email("baska-" + UUID.randomUUID() + "@test.invalid")
                .password("onemsiz-hash")
                .role(Role.USER)
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("3) kullanılmış refresh token tekrar gelince hata fırlıyor AMA aile iptali veritabanında kalıcı")
    void tekrarKullanim_aileIptaliKalici() {
        User kullanici = kullaniciKaydet();
        String ilkToken = refreshTokenService.createForLogin(kullanici);
        refreshTokenService.rotate(ilkToken);

        assertThat(aktifTokenSayisi(kullanici.getId())).isEqualTo(2);

        assertThatThrownBy(() -> refreshTokenService.rotate(ilkToken))
                .isInstanceOfSatisfying(BusinessException.class,
                          e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.AUTHENTICATION_REQUIRED));

        assertThat(aktifTokenSayisi(kullanici.getId())).isZero();
    }

    @Test
    @Timeout(30)
    @DisplayName("4) aynı refresh token ile iki paralel yenileme: yalnızca biri başarılı, aile iptal ediliyor")
    void paralelYenileme_yalnizcaBiriBasarili() throws Exception {
        User kullanici = kullaniciKaydet();
        String token = refreshTokenService.createForLogin(kullanici);

        CountDownLatch hazir = new CountDownLatch(2);
        CountDownLatch basla = new CountDownLatch(1);

        Callable<Boolean> gorev = () -> {
            hazir.countDown();
            basla.await();
            try {
                refreshTokenService.rotate(token);
                return true;
            } catch (BusinessException e) {
                return false;
            }
        };

        ExecutorService havuz = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> sonuc1 = havuz.submit(gorev);
            Future<Boolean> sonuc2 = havuz.submit(gorev);

            hazir.await();
            basla.countDown();

            int basariliSayisi = (sonuc1.get(10, TimeUnit.SECONDS) ? 1 : 0)
                    + (sonuc2.get(10, TimeUnit.SECONDS) ? 1 : 0);

            assertThat(basariliSayisi).isEqualTo(1);
            assertThat(aktifTokenSayisi(kullanici.getId())).isZero();
        } finally {
            havuz.shutdownNow();
        }
    }
}