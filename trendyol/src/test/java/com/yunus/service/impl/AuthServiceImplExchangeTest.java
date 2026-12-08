package com.yunus.service.impl;

import com.yunus.dto.auth.AuthResponse;
import com.yunus.dto.auth.OAuth2ExchangeRequest;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.UserRepository;
import com.yunus.service.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthServiceImpl.exchangeOAuth2Code")
class AuthServiceImplExchangeTest {

    @Mock
    JwtService jwtService;
    @Mock PasswordEncoder passwordEncoder;
    @Mock UserRepository userRepository;
    @Mock AuthenticationManager authenticationManager;
    @Mock
    RefreshTokenService refreshTokenService;
    @Mock
    LoginAttemptService loginAttemptService;
    @Mock
    OAuth2ExchangeCodeService exchangeCodeService;

    @InjectMocks
    AuthServiceImpl authService;

    private static OAuth2ExchangeRequest istek(String kod) {
        OAuth2ExchangeRequest istek = new OAuth2ExchangeRequest();
        istek.setCode(kod);
        return istek;
    }

    @Test
    @DisplayName("geçerli kod → o kullanıcı için access + refresh token döner")
    void gecerliKod_tokenDoner() {
        User ali = User.builder().id(42L).username("ali").role(Role.USER).build();
        when(exchangeCodeService.consume("gecerli-kod")).thenReturn(Optional.of(42L));
        when(userRepository.findByIdAndDeletedAtIsNull(42L)).thenReturn(Optional.of(ali));
        when(jwtService.generateToken(org.mockito.ArgumentMatchers.any(UserPrincipal.class))).thenReturn("access-token");
        when(refreshTokenService.createForLogin(ali)).thenReturn("refresh-token");

        AuthResponse yanit = authService.exchangeOAuth2Code(istek("gecerli-kod"));

        assertThat(yanit.getToken()).isEqualTo("access-token");
        assertThat(yanit.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(yanit.getUsername()).isEqualTo("ali");
        assertThat(yanit.getMessage()).isEqualTo("Google ile giriş başarılı");

        // Token DOĞRU kişi için mi üretildi? Kodun işaret ettiği kullanıcı (42) olmalı
        ArgumentCaptor<UserPrincipal> principal = ArgumentCaptor.forClass(UserPrincipal.class);
        verify(jwtService).generateToken(principal.capture());
        assertThat(principal.getValue().getId()).isEqualTo(42L);
    }

    @Test
    @DisplayName("geçersiz/kullanılmış/süresi dolmuş kod → 401 OAUTH2_INVALID_CODE, kullanıcı aranmaz, token üretilmez")
    void gecersizKod_reddedilir() {
        when(exchangeCodeService.consume("bozuk-kod")).thenReturn(Optional.empty());

        BusinessException hata = assertThrows(BusinessException.class,
                () -> authService.exchangeOAuth2Code(istek("bozuk-kod")));

        assertThat(hata.getErrorType()).isEqualTo(ErrorType.OAUTH2_INVALID_CODE);
        verifyNoInteractions(userRepository, jwtService, refreshTokenService);
    }

    @Test
    @DisplayName("kod geçerli ama kullanıcı bu arada silinmiş → aynı 401, token üretilmez")
    void kullaniciSilinmis_reddedilir() {
        when(exchangeCodeService.consume("gecerli-kod")).thenReturn(Optional.of(42L));
        when(userRepository.findByIdAndDeletedAtIsNull(42L)).thenReturn(Optional.empty());

        BusinessException hata = assertThrows(BusinessException.class,
                () -> authService.exchangeOAuth2Code(istek("gecerli-kod")));

        assertThat(hata.getErrorType()).isEqualTo(ErrorType.OAUTH2_INVALID_CODE);
        verifyNoInteractions(jwtService, refreshTokenService);
    }
}