package com.yunus.controller;

import com.yunus.config.OAuth2LoginFailureHandler;      // YENİ
import com.yunus.config.OAuth2LoginSuccessHandler;      // YENİ
import com.yunus.config.RestAccessDeniedHandler;
import com.yunus.config.RestAuthenticationEntryPoint;
import com.yunus.config.SecurityConfig;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.model.UserPrincipal;
import com.yunus.service.CustomUserDetailsService;
import com.yunus.service.JwtService;
import com.yunus.service.OrderService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import({SecurityConfig.class, RestAccessDeniedHandler.class, RestAuthenticationEntryPoint.class, JwtService.class})
@TestPropertySource(properties = {
        "jwt.secret=YnUteWFsbml6Y2EtdGVzdC1pY2luLXVyZXRpbG1pcy1hbmFodGFyLTAxMjM0NTY3ODktYWJjZGVm",
        "jwt.expiration=900000"
})
@DisplayName("JwtFilter (gerçek JWT ile)")
class OrderControllerJwtTest {

    private static final String TEST_SECRET =
            "YnUteWFsbml6Y2EtdGVzdC1pY2luLXVyZXRpbG1pcy1hbmFodGFyLTAxMjM0NTY3ODktYWJjZGVm";
    private static final String BASKA_ANAHTAR =
            "YmFza2EtYmlyLXRlc3QtYW5haHRhcmktaW16YS11eXVzbWF6bGlnaS1pY2luLTk4NzY1NDMyMTA=";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtService jwtService;               // gerçek JwtService: token'lar gerçekten imzalanıp doğrulanıyor

    @MockitoBean
    CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    OrderService orderService;

    @MockitoBean                                         // YENİ: SecurityConfig'in istediği handler'lar
    OAuth2LoginSuccessHandler oAuth2LoginSuccessHandler;

    @MockitoBean                                         // YENİ
    OAuth2LoginFailureHandler oAuth2LoginFailureHandler;

    private final UserPrincipal kullanici = principal(1L, Role.USER);   // id = 1 → token'ın sub'ı "1" olacak
    private final UserPrincipal admin = principal(2L, Role.ADMIN);      // id = 2 → sub "2"

    private static UserPrincipal principal(Long id, Role rol) {
        return new UserPrincipal(User.builder().id(id).username("kullanici-" + id).role(rol).build());
    }

    private static SecretKey anahtar(String base64) {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64));
    }

    // Ortak kontrol: istek 401 + JSON gövdeyle reddedilmeli ve controller'a hiç ulaşmamalı
    private void reddedilir(String authorizationBasligi) throws Exception {
        mockMvc.perform(get("/api/orders/my").header(HttpHeaders.AUTHORIZATION, authorizationBasligi))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("geçerli USER token'ı: istek geçer ve controller'a filtrenin kurduğu UserPrincipal ulaşır")
    void gecerliToken_kimlikKurulur() throws Exception {
        String token = jwtService.generateToken(kullanici);
        when(customUserDetailsService.loadUserById(1L)).thenReturn(kullanici);        // DEĞİŞTİ: ada göre değil id'ye göre

        mockMvc.perform(get("/api/orders/get/10").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        verify(orderService).getOrderById(eq(10L), same(kullanici));
    }

    @Test
    @DisplayName("geçerli ADMIN token'ı: admin ucu 200 (yetki, token'dan değil kullanıcı kaydından geliyor)")
    void gecerliAdminToken_adminUcu200() throws Exception {
        String token = jwtService.generateToken(admin);
        when(customUserDetailsService.loadUserById(2L)).thenReturn(admin);            // DEĞİŞTİ

        mockMvc.perform(get("/api/orders/all").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("geçerli USER token'ı admin ucunda 403 (kimlik var ama yetki yok)")
    void gecerliUserToken_adminUcu403() throws Exception {
        String token = jwtService.generateToken(kullanici);
        when(customUserDetailsService.loadUserById(1L)).thenReturn(kullanici);        // DEĞİŞTİ

        mockMvc.perform(get("/api/orders/all").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("başlık 'Bearer ' ile başlamıyorsa token hiç okunmaz → 401")
    void bearerOnekiYok_401() throws Exception {
        String token = jwtService.generateToken(kullanici);

        reddedilir(token);

        verify(customUserDetailsService, never()).loadUserById(any());                // DEĞİŞTİ
    }

    @Test
    @DisplayName("rastgele metin token → 401, 500 değil; kullanıcı aranmaz")
    void rastgeleMetin_401() throws Exception {
        reddedilir("Bearer bu.bir.token.degil");

        verify(customUserDetailsService, never()).loadUserById(any());                // DEĞİŞTİ
    }

    @Test
    @DisplayName("başka bir anahtarla imzalanmış token → 401 (imza uyuşmuyor)")
    void yanlisAnahtarlaImzali_401() throws Exception {
        String sahte = Jwts.builder()
                .subject("1")                                    // DEĞİŞTİ: yeni formatta sub = id
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900_000))
                .signWith(anahtar(BASKA_ANAHTAR))                // ama yanlış anahtarla imzalı
                .compact();

        reddedilir("Bearer " + sahte);

        verify(customUserDetailsService, never()).loadUserById(any());                // DEĞİŞTİ
    }

    @Test
    @DisplayName("süresi dolmuş token → 401 (imza doğru olsa bile)")
    void suresiDolmus_401() throws Exception {
        String eski = Jwts.builder()
                .subject("1")                                    // DEĞİŞTİ
                .issuedAt(new Date(System.currentTimeMillis() - 2 * 60 * 60 * 1000))
                .expiration(new Date(System.currentTimeMillis() - 60 * 60 * 1000))
                .signWith(anahtar(TEST_SECRET))
                .compact();

        reddedilir("Bearer " + eski);

        verify(customUserDetailsService, never()).loadUserById(any());                // DEĞİŞTİ
    }

    @Test
    @DisplayName("imzasız token (alg=none saldırısı) → 401")
    void imzasizToken_401() throws Exception {
        String imzasiz = Jwts.builder()
                .subject("2")                                    // DEĞİŞTİ: admin'in id'si; saldırgan admin gibi görünmeye çalışıyor
                .expiration(new Date(System.currentTimeMillis() + 900_000))
                .compact();                                      // signWith yok → imzasız

        reddedilir("Bearer " + imzasiz);

        verify(customUserDetailsService, never()).loadUserById(any());                // DEĞİŞTİ
    }

    @Test
    @DisplayName("token geçerli ama kullanıcı artık yok (silinmiş) → 401")
    void kullaniciBulunamadi_401() throws Exception {
        String token = jwtService.generateToken(kullanici);
        when(customUserDetailsService.loadUserById(1L))                                // DEĞİŞTİ
                .thenThrow(new UsernameNotFoundException("yok"));

        reddedilir("Bearer " + token);

        verify(customUserDetailsService).loadUserById(1L);                            // DEĞİŞTİ
    }

    @Test
    @DisplayName("token'daki id ile yüklenen kullanıcının id'si uyuşmuyorsa → 401")
    void tokenKimligiUyusmuyor_401() throws Exception {                               // DEĞİŞTİ: ad değil id karşılaştırılıyor
        String token = jwtService.generateToken(kullanici);                          // sub = "1"
        UserPrincipal baskasi = new UserPrincipal(
                User.builder().id(9L).username("baska-biri").role(Role.USER).build());
        when(customUserDetailsService.loadUserById(1L)).thenReturn(baskasi);         // id=1 istendi, id=9 geldi

        reddedilir("Bearer " + token);                                               // isTokenValid: 1 ≠ 9 → false
    }

    @Test
    @DisplayName("eski formattaki token (sub = kullanıcı adı) → 401, 500 değil")
    void eskiFormatToken_401() throws Exception {                                     // YENİ TEST
        // Adım 10'dan önce üretilmiş bir token'ı taklit ediyoruz: imza DOĞRU, süre DOLMAMIŞ,
        // ama sub alanında id yerine kullanıcı adı var.
        String eskiFormat = Jwts.builder()
                .subject("kullanici-1")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900_000))
                .signWith(anahtar(TEST_SECRET))
                .compact();

        // Long.valueOf("kullanici-1") → NumberFormatException → filtrenin catch'i yakalar → kimlik kurulmaz → 401
        reddedilir("Bearer " + eskiFormat);

        verify(customUserDetailsService, never()).loadUserById(any());
    }
}