package com.yunus.service;

import com.yunus.entity.User;
import com.yunus.entity.UserIdentity;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.repository.UserIdentityRepository;
import com.yunus.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("OAuth2AccountService")
class OAuth2AccountServiceTest {

    private static final String GOOGLE = "https://accounts.google.com";
    private static final String SUB = "google-sub-123";

    @Mock
    UserRepository userRepository;

    @Mock
    UserIdentityRepository userIdentityRepository;

    @InjectMocks
    OAuth2AccountService service;

    private static OidcUser googleKullanicisi(String email, Boolean emailVerified) {
        OidcIdToken.Builder token = OidcIdToken.withTokenValue("test-id-token")
                .issuer(GOOGLE)
                .subject(SUB)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("email", email);
        if (emailVerified != null) {
            token.claim("email_verified", emailVerified);
        }
        return new DefaultOidcUser(List.of(), token.build());
    }

    private static User kullanici(LocalDateTime silinmeTarihi) {
        return User.builder()
                .id(42L)
                .username("ali")
                .email("ali@gmail.com")
                .role(Role.USER)
                .deletedAt(silinmeTarihi)
                .build();
    }

    private void kimlikKayitli(User user) {
        UserIdentity kimlik = UserIdentity.builder().user(user).issuer(GOOGLE).subject(SUB).build();
        when(userIdentityRepository.findByIssuerAndSubject(GOOGLE, SUB)).thenReturn(Optional.of(kimlik));
    }

    private void kimlikYok() {
        when(userIdentityRepository.findByIssuerAndSubject(GOOGLE, SUB)).thenReturn(Optional.empty());
    }

    private void hicbirSeyKaydedilmedi() {
        verify(userRepository, never()).save(any(User.class));
        verify(userIdentityRepository, never()).save(any(UserIdentity.class));
    }

    @Nested
    @DisplayName("Google hesabı daha önce bağlanmış")
    class KimlikKayitli {

        @Test
        @DisplayName("aktif kullanıcı → aynı kullanıcı döner; e-posta kontrolü ve kayıt yapılmaz")
        void aktifKullanici_doner() {
            User mevcut = kullanici(null);
            kimlikKayitli(mevcut);

            User sonuc = service.findOrCreateUser(googleKullanicisi("yeni-adres@baska.com", false));

            assertThat(sonuc).isSameAs(mevcut);
            verify(userRepository, never()).existsByEmail(any());
            hicbirSeyKaydedilmedi();
        }

        @Test
        @DisplayName("silinmiş kullanıcı → 403 OAUTH2_ACCOUNT_DISABLED")
        void silinmisKullanici_reddedilir() {
            kimlikKayitli(kullanici(LocalDateTime.now().minusDays(1)));

            BusinessException hata = assertThrows(BusinessException.class,
                    () -> service.findOrCreateUser(googleKullanicisi("ali@gmail.com", true)));

            assertThat(hata.getErrorType()).isEqualTo(ErrorType.OAUTH2_ACCOUNT_DISABLED);
            hicbirSeyKaydedilmedi();
        }
    }

    @Nested
    @DisplayName("Google hesabı ilk kez geliyor")
    class IlkGiris {

        @ParameterizedTest(name = "email_verified = {0} → 403")
        @NullSource
        @ValueSource(booleans = false)
        @DisplayName("e-posta doğrulanmamış → 403 OAUTH2_EMAIL_NOT_VERIFIED, e-posta veritabanında aranmaz bile")
        void dogrulanmamisEposta_reddedilir(Boolean dogrulandi) {
            kimlikYok();

            BusinessException hata = assertThrows(BusinessException.class,
                    () -> service.findOrCreateUser(googleKullanicisi("ali@gmail.com", dogrulandi)));

            assertThat(hata.getErrorType()).isEqualTo(ErrorType.OAUTH2_EMAIL_NOT_VERIFIED);
            verify(userRepository, never()).existsByEmail(any());
            hicbirSeyKaydedilmedi();
        }

        @Test
        @DisplayName("e-posta başka hesapta kayıtlı (harf farkı olsa bile) → 409, otomatik bağlama YOK")
        void kayitliEposta_reddedilir() {
            kimlikYok();
            when(userRepository.existsByEmail("ali@gmail.com")).thenReturn(true);

            BusinessException hata = assertThrows(BusinessException.class,
                    () -> service.findOrCreateUser(googleKullanicisi("Ali@Gmail.COM", true)));

            assertThat(hata.getErrorType()).isEqualTo(ErrorType.OAUTH2_EMAIL_ALREADY_REGISTERED);
            hicbirSeyKaydedilmedi();
        }

        @Test
        @DisplayName("yeni kullanıcı → şifresiz USER oluşur, e-posta küçük harf, kimlik (iss, sub) ile bağlanır")
        void yeniKullanici_olusturulur() {
            kimlikYok();
            when(userRepository.save(any(User.class))).thenAnswer(cagri -> cagri.getArgument(0));

            User sonuc = service.findOrCreateUser(googleKullanicisi("Ali.Veli@Gmail.COM", true));

            assertThat(sonuc.getEmail()).isEqualTo("ali.veli@gmail.com");
            assertThat(sonuc.getUsername()).isEqualTo("ali.veli");
            assertThat(sonuc.getPassword()).isNull();
            assertThat(sonuc.getRole()).isEqualTo(Role.USER);

            ArgumentCaptor<UserIdentity> kimlik = ArgumentCaptor.forClass(UserIdentity.class);
            verify(userIdentityRepository).save(kimlik.capture());
            assertThat(kimlik.getValue().getIssuer()).isEqualTo(GOOGLE);
            assertThat(kimlik.getValue().getSubject()).isEqualTo(SUB);
            assertThat(kimlik.getValue().getUser()).isSameAs(sonuc);
        }

        @Test
        @DisplayName("kullanıcı adı doluysa sonuna sayı eklenir: ali → ali2 → ali3")
        void kullaniciAdiCakismasi_sayiEklenir() {
            kimlikYok();
            when(userRepository.save(any(User.class))).thenAnswer(cagri -> cagri.getArgument(0));
            when(userRepository.existsByUsername("ali")).thenReturn(true);
            when(userRepository.existsByUsername("ali2")).thenReturn(true);
            when(userRepository.existsByUsername("ali3")).thenReturn(false);

            User sonuc = service.findOrCreateUser(googleKullanicisi("ali@gmail.com", true));

            assertThat(sonuc.getUsername()).isEqualTo("ali3");
        }

        @Test
        @DisplayName("@ öncesi izinli karakter içermiyorsa (ör. Türkçe harfler) → 'kullanici'")
        void gecersizKarakterler_varsayilanAd() {
            kimlikYok();
            when(userRepository.save(any(User.class))).thenAnswer(cagri -> cagri.getArgument(0));

            User sonuc = service.findOrCreateUser(googleKullanicisi("ğü@gmail.com", true));

            assertThat(sonuc.getUsername()).isEqualTo("kullanici");
        }
    }
}