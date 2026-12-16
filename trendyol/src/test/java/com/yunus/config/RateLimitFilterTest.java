package com.yunus.config;

import com.yunus.exception.ErrorType;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// UÇTAN UCA: gerçek Spring context (Postgres + Redis) + MockMvc ile gerçek HTTP isteği.
// Filtre kaydı (FilterRegistrationBean), URL kalıbı (/api/auth/*), sıra ve hata JSON'u birlikte test edilir.
// Limit testte 3'e düşürülüyor (20 isteği atmak yerine) → bu yüzden ayrı bir Spring context açılır.
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.rate-limit.auth.max-requests=3")
@DisplayName("RateLimitFilter (uçtan uca HTTP)")
class RateLimitFilterTest extends AbstractIntegrationTest {

    private static final String IP_A = "10.1.1.1";
    private static final String IP_B = "10.1.1.2";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    StringRedisTemplate redisTemplate;

    @BeforeEach
    void temizle() {
        redisTemplate.delete(List.of("rate:auth:" + IP_A, "rate:auth:" + IP_B));
    }

    // Boş gövdeli login isteği: @Valid onu 400 ile reddeder. Bilerek böyle: gerçek bir giriş denemesi
    // yapmıyoruz → LoginAttemptService'in hesap kilidi (o da 429 döner) testi karıştırmasın
    private MockHttpServletRequestBuilder bosLogin(String ip) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .with(istek -> {
                    istek.setRemoteAddr(ip);     // isteğin geldiği IP'yi biz belirliyoruz
                    return istek;
                });
    }

    @Test
    @DisplayName("aynı IP'den 4. auth isteği → 429 + Retry-After + standart hata JSON'u")
    void dorduncuIstek_429() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(bosLogin(IP_A)).andExpect(status().isBadRequest());   // filtreden geçti, @Valid reddetti
        }

        MockHttpServletResponse cevap = mockMvc.perform(bosLogin(IP_A))
                .andExpect(status().isTooManyRequests())                                         // 429
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))                                      // GlobalExceptionHandler formatı
                .andExpect(jsonPath("$.message").value(ErrorType.TOO_MANY_REQUESTS.getMessage()))
                .andExpect(jsonPath("$.path").value("/api/auth/login"))
                .andReturn().getResponse();

        assertThat(Long.parseLong(cevap.getHeader("Retry-After"))).isBetween(1L, 60L);
    }

    @Test
    @DisplayName("bir IP engellenince başka IP etkilenmez")
    void farkliIp_etkilenmez() throws Exception {
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(bosLogin(IP_A));
        }

        mockMvc.perform(bosLogin(IP_B)).andExpect(status().isBadRequest());   // B filtreden geçiyor (429 değil)
    }

    @Test
    @DisplayName("/api/auth dışındaki adresler sınırlanmaz (filtre sadece /api/auth/* üzerinde)")
    void authDisiAdresler_sinirlanmaz() throws Exception {
        for (int i = 0; i < 5; i++) {                                         // limit 3, ama 5 istek atıyoruz
            mockMvc.perform(get("/api/products/getAll").with(istek -> {
                        istek.setRemoteAddr(IP_A);
                        return istek;
                    }))
                    .andExpect(status().isOk());
        }
    }
}