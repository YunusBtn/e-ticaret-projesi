package com.yunus.integration;

import com.yunus.support.AbstractIntegrationTest;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Tarayıcı adres çubuğundan gelen istek "Accept: text/html" taşır, Swagger ve Postman taşımaz.
// Hata bu yüzden uzun süre görülmedi: diğer testler de bu başlığı göndermiyordu
@DisplayName("Tarayıcıdan gelen istekte hata kodu 500'e dönüşmez")
class TarayiciHataCevabiTest extends AbstractIntegrationTest {

    // Chrome'un gönderdiği başlığın kısaltılmışı
    private static final String TARAYICI = "text/html,application/xhtml+xml,application/xml;q=0.9";

    @Autowired WebApplicationContext context;
    @Autowired Filter springSecurityFilterChain;
    private MockMvc mockMvc;

    @BeforeEach
    void hazirla() {
        // Güvenlik filtreleri dahil: 401'i üreten onlar
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("doğru kod ve JSON gövde döner")
    @CsvSource({
            "/api/orders/my,           401",   // giriş yapılmamış
            "/olmayan-adres,           401",   // giriş yapmayana adresin var olmadığını da söylemiyoruz
            "/api/products/get/999999, 404",   // herkese açık ama ürün yok
            "/api/products/get/abc,    400"    // id sayı değil
    })
    void hataKoduKorunur(String adres, int beklenen) throws Exception {
        MockHttpServletResponse cevap = gonder(get(adres));

        assertThat(cevap.getStatus()).isEqualTo(beklenen);
        assertThat(cevap.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(cevap.getContentAsString()).contains("\"status\":" + beklenen);
    }

    @Test
    @DisplayName("alan doğrulama hatası da 400 ve JSON döner")
    void dogrulamaHatasi() throws Exception {
        MockHttpServletResponse cevap = gonder(
                post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"));

        assertThat(cevap.getStatus()).isEqualTo(400);
        assertThat(cevap.getContentAsString()).contains("\"fieldErrors\":{\"");
    }

    private MockHttpServletResponse gonder(MockHttpServletRequestBuilder istek) throws Exception {
        return mockMvc.perform(istek.header("Accept", TARAYICI)).andReturn().getResponse();
    }
}