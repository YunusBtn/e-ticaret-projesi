package com.yunus.integration;

import com.yunus.entity.RefreshToken;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.job.TokenCleanupJob;
import com.yunus.repository.RefreshTokenRepository;
import com.yunus.repository.UserRepository;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Refresh token temizliği (gerçek PostgreSQL)")
class TokenTemizligiTest extends AbstractIntegrationTest {

    @Autowired TokenCleanupJob tokenCleanupJob;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired UserRepository userRepository;

    @Value("${app.token.cleanup-cron}")
    String cron;

    @Test
    @DisplayName("sadece süresi dolanlar silinir; kullanılmış ama dolmamış token kalır")
    void sadeceSuresiDolanlarSilinir() {
        String ek = UUID.randomUUID().toString().substring(0, 8);
        User kullanici = userRepository.save(User.builder()
                .username("token-" + ek)
                .email("token-" + ek + "@test.invalid")
                .role(Role.USER)
                .build());
        LocalDateTime simdi = LocalDateTime.now();

        Long dolmus = tokenKaydet(kullanici, simdi.minusMinutes(1), null);
        Long dolmusVeKullanilmis = tokenKaydet(kullanici, simdi.minusDays(1), simdi.minusDays(2));
        Long gecerli = tokenKaydet(kullanici, simdi.plusDays(1), null);
        Long kullanilmisAmaDolmamis = tokenKaydet(kullanici, simdi.plusDays(1), simdi.minusHours(1));

        tokenCleanupJob.deleteExpiredTokens();

        assertThat(refreshTokenRepository.existsById(dolmus)).isFalse();
        assertThat(refreshTokenRepository.existsById(dolmusVeKullanilmis)).isFalse();
        assertThat(refreshTokenRepository.existsById(gecerli)).isTrue();
        assertThat(refreshTokenRepository.existsById(kullanilmisAmaDolmamis)).isTrue();
    }

    @Test
    @DisplayName("iş gerçekten zamanlanmış: Türkiye saatiyle her gece 03:00")
    void cron_herGeceUcte() throws NoSuchMethodException {
        Scheduled ayar = TokenCleanupJob.class.getMethod("deleteExpiredTokens").getAnnotation(Scheduled.class);
        assertThat(ayar).as("@Scheduled unutulursa iş hiç çalışmaz").isNotNull();
        assertThat(ayar.zone()).isEqualTo("Europe/Istanbul");

        LocalDateTime sonraki = CronExpression.parse(cron)
                .next(LocalDateTime.of(2026, 12, 19, 12, 0));
        assertThat(sonraki).isEqualTo(LocalDateTime.of(2026, 12, 20, 3, 0));
    }

    private Long tokenKaydet(User kullanici, LocalDateTime sonaErer, LocalDateTime kullanildi) {
        return refreshTokenRepository.save(RefreshToken.builder()
                .user(kullanici)
                .tokenHash("test-" + UUID.randomUUID())
                .familyId(UUID.randomUUID().toString())
                .expiresAt(sonaErer)
                .usedAt(kullanildi)
                .build()).getId();
    }
}