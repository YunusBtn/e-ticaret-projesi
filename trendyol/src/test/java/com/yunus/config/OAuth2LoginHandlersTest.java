package com.yunus.config;

import com.yunus.entity.User;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.service.OAuth2AccountService;
import com.yunus.service.OAuth2ExchangeCodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("OAuth2 giriş handler'ları")
class OAuth2LoginHandlersTest {

    private static final String REDIRECT_URI = "http://localhost:3000/oauth2/callback";   // ayarlardaki sabit ön yüz adresi

    @Mock
    OAuth2AccountService accountService;

    @Mock
    OAuth2ExchangeCodeService exchangeCodeService;

    @InjectMocks
    OAuth2LoginSuccessHandler successHandler;                 // iki mock constructor'dan verilir

    private final OAuth2LoginFailureHandler failureHandler = new OAuth2LoginFailureHandler();   // bağımlılığı yok, elle oluşturuyoruz

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void ayarla() {
        // @Value alanlarını Spring olmadan doldur
        ReflectionTestUtils.setField(successHandler, "redirectUri", REDIRECT_URI);
        ReflectionTestUtils.setField(failureHandler, "redirectUri", REDIRECT_URI);
    }

    private static OidcUser googleKullanicisi() {
        OidcIdToken token = OidcIdToken.withTokenValue("test-id-token")
                .issuer("https://accounts.google.com")
                .subject("google-sub-123")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        return new DefaultOidcUser(List.of(), token);
    }

    @Nested
    @DisplayName("OAuth2LoginSuccessHandler")
    class Basari {

        @Test
        @DisplayName("başarılı giriş → ön yüze SADECE tek kullanımlık kod gider; token URL'de yok")
        void basarili_sadeceKodIleYonlendirir() throws Exception {
            OidcUser google = googleKullanicisi();
            when(accountService.findOrCreateUser(google)).thenReturn(User.builder().id(42L).build());
            when(exchangeCodeService.issue(42L)).thenReturn("tek-kullanimlik-kod");

            // Handler sadece getPrincipal() kullandığı için basit bir test Authentication'ı yeterli
            successHandler.onAuthenticationSuccess(request, response, new TestingAuthenticationToken(google, null));

            // Birebir eşitlik: URL'de 'code' dışında hiçbir parametre (token, refreshToken vb.) yok
            assertThat(response.getRedirectedUrl()).isEqualTo(REDIRECT_URI + "?code=tek-kullanimlik-kod");
        }

        @Test
        @DisplayName("iş kuralı reddederse → ?error=<HATA_ADI> ile yönlendirilir, kod üretilmez")
        void isKuraliReddi_hataIleYonlendirir() throws Exception {
            OidcUser google = googleKullanicisi();
            when(accountService.findOrCreateUser(google))
                    .thenThrow(new BusinessException(ErrorType.OAUTH2_EMAIL_ALREADY_REGISTERED));

            successHandler.onAuthenticationSuccess(request, response, new TestingAuthenticationToken(google, null));

            assertThat(response.getRedirectedUrl())
                    .isEqualTo(REDIRECT_URI + "?error=OAUTH2_EMAIL_ALREADY_REGISTERED");
            verify(exchangeCodeService, never()).issue(any());      // reddedilen girişe kod verilmez
        }

        @Test
        @DisplayName("istekte başka bir adres olsa bile → yalnızca ayarlardaki adrese gidilir (open redirect yok)")
        void saldirganAdresi_dikkateAlinmaz() throws Exception {
            OidcUser google = googleKullanicisi();
            when(accountService.findOrCreateUser(google)).thenReturn(User.builder().id(42L).build());
            when(exchangeCodeService.issue(42L)).thenReturn("tek-kullanimlik-kod");

            // Saldırganın hazırladığı bağlantı: yönlendirme adresini değiştirmeye çalışıyor
            request.setParameter("redirect_uri", "https://saldirgan.example/calinti");
            request.addHeader("Referer", "https://saldirgan.example");

            successHandler.onAuthenticationSuccess(request, response, new TestingAuthenticationToken(google, null));

            assertThat(response.getRedirectedUrl()).startsWith(REDIRECT_URI + "?");
            assertThat(response.getRedirectedUrl()).doesNotContain("saldirgan");
        }
    }

    @Nested
    @DisplayName("OAuth2LoginFailureHandler")
    class Basarisizlik {

        @Test
        @DisplayName("Google/state/nonce hatası → genel ?error=OAUTH2_LOGIN_FAILED; iç ayrıntı URL'ye sızmaz")
        void hata_genelKodIleYonlendirir() throws Exception {
            AuthenticationException hata = new OAuth2AuthenticationException(
                    new OAuth2Error("invalid_nonce"), "iç ayrıntı: nonce uyuşmadı");

            failureHandler.onAuthenticationFailure(request, response, hata);

            assertThat(response.getRedirectedUrl()).isEqualTo(REDIRECT_URI + "?error=OAUTH2_LOGIN_FAILED");
        }
    }
}