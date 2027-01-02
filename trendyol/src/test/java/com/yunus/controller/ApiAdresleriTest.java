package com.yunus.controller;

import com.yunus.config.OAuth2LoginFailureHandler;
import com.yunus.config.OAuth2LoginSuccessHandler;
import com.yunus.config.RestAccessDeniedHandler;
import com.yunus.config.RestAuthenticationEntryPoint;
import com.yunus.config.SecurityConfig;
import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.model.UserPrincipal;
import com.yunus.service.CustomUserDetailsService;
import com.yunus.service.JwtService;
import com.yunus.service.OrderService;
import com.yunus.service.PaymentService;
import com.yunus.service.ProductService;
import com.yunus.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * NE İŞE YARAR? Ürün, kullanıcı ve ödeme adreslerinin kime açık olduğunu sınar; eski adreslerin kalktığını doğrular.
 * <p>
 * HANGİ SORUN? Yetki testi sadece siparişte vardı. Adres değişirken bir @PreAuthorize düşse ya da SecurityConfig'teki
 * kural yeni adresi kapsamasa bunu kimse fark etmezdi.
 * <p>
 * BAĞLANTILARI: ProductController, UserController, PaymentController, SecurityConfig. Servisler sahte:
 * burada iş kuralı değil, sadece "istek kapıdan geçiyor mu?" sorusu var. Siparişinki OrderControllerSecurityTest'te.
 */
@WebMvcTest({ProductController.class, UserController.class, PaymentController.class, OrderController.class})
@Import({SecurityConfig.class, RestAccessDeniedHandler.class, RestAuthenticationEntryPoint.class})
@DisplayName("API adresleri ve yetkileri")
class ApiAdresleriTest {

    // Ürün ve kullanıcı isteklerinin ikisi için de geçerli gövde; fazladan alanlar yok sayılır.
    // Gövde neden hep gidiyor? Doğrulama @PreAuthorize'dan önce çalışır: boş gövde 403 yerine 400 alırdı
    private static final String GOVDE = """
            {"name": "Kalem", "description": "Mavi", "price": 10, "stockQuantity": 5,
             "username": "ayse", "email": "ayse@example.com", "password": "gizli-123"}
            """;

    @Autowired MockMvc mockMvc;

    @MockitoBean ProductService productService;
    @MockitoBean UserService userService;
    @MockitoBean PaymentService paymentService;
    @MockitoBean OrderService orderService;

    // SecurityConfig'in ve JwtFilter'ın istediği parçalar
    @MockitoBean JwtService jwtService;
    @MockitoBean CustomUserDetailsService customUserDetailsService;
    @MockitoBean OAuth2LoginSuccessHandler oAuth2LoginSuccessHandler;
    @MockitoBean OAuth2LoginFailureHandler oAuth2LoginFailureHandler;

    private final UserPrincipal kullanici = principal(1L, Role.USER);
    private final UserPrincipal admin = principal(2L, Role.ADMIN);

    private static UserPrincipal principal(Long id, Role rol) {
        return new UserPrincipal(User.builder().id(id).username("kullanici-" + id).role(rol).build());
    }

    private static MockHttpServletRequestBuilder istek(String metot, String adres) {
        return request(HttpMethod.valueOf(metot), adres).contentType(MediaType.APPLICATION_JSON).content(GOVDE);
    }

    @ParameterizedTest(name = "giriş yapmadan: {0} {1} -> 200")
    @CsvSource({
            "GET, /api/products",
            "GET, /api/products/1"
    })
    void urunOkumakHerkeseAcik(String metot, String adres) throws Exception {
        mockMvc.perform(istek(metot, adres)).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "giriş yapmadan: {0} {1} -> 401")
    @CsvSource({
            "POST,   /api/products",
            "PUT,    /api/products/1",
            "DELETE, /api/products/1",
            "GET,    /api/users",
            "POST,   /api/users",
            "GET,    /api/users/5",
            "PUT,    /api/users/5",
            "DELETE, /api/users/5",
            "POST,   /api/payments"
    })
    void girisYapmayan401(String metot, String adres) throws Exception {
        mockMvc.perform(istek(metot, adres)).andExpect(status().isUnauthorized());

        verifyNoInteractions(productService, userService, paymentService);
    }

    @ParameterizedTest(name = "USER: {0} {1} -> 403")
    @CsvSource({
            "POST,   /api/products",
            "PUT,    /api/products/1",
            "DELETE, /api/products/1",
            "GET,    /api/users",
            "POST,   /api/users",
            "PUT,    /api/users/5",
            "DELETE, /api/users/5"
    })
    void musteriYoneticiIsiniYapamaz403(String metot, String adres) throws Exception {
        mockMvc.perform(istek(metot, adres).with(user(kullanici))).andExpect(status().isForbidden());

        verifyNoInteractions(productService, userService);
    }

    // Aynı istekler yöneticide geçiyor: yukarıdaki 403'ün sebebi adresin yanlış olması değil, rol
    @ParameterizedTest(name = "ADMIN: {0} {1} -> {2}")
    @CsvSource({
            "POST,   /api/products,   201",
            "PUT,    /api/products/1, 200",
            "DELETE, /api/products/1, 204",
            "GET,    /api/users,      200",
            "POST,   /api/users,      201",
            "PUT,    /api/users/5,    200",
            "DELETE, /api/users/5,    204"
    })
    void yoneticiYapabilir(String metot, String adres, int beklenen) throws Exception {
        mockMvc.perform(istek(metot, adres).with(user(admin))).andExpect(status().is(beklenen));
    }

    // En yetkili kullanıcıyla deniyoruz: red, yetkiden değil adresin artık olmamasından gelsin
    @ParameterizedTest(name = "eski adres: {0} {1} -> 4xx")
    @CsvSource({
            "GET,    /api/products/getAll",
            "POST,   /api/products/create",
            "PUT,    /api/products/update/1",
            "DELETE, /api/products/delete/1",
            "GET,    /api/users/get/all",
            "POST,   /api/orders/create",
            "GET,    /api/orders/all",
            "POST,   /api/payments/create"
    })
    void eskiAdresCalismaz(String metot, String adres) throws Exception {
        mockMvc.perform(istek(metot, adres).with(user(admin))).andExpect(status().is4xxClientError());

        verifyNoInteractions(productService, userService, paymentService, orderService);
    }
}
