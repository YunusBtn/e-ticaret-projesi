# Modül 05 — Güvenlik Altyapısı (Filtre Zinciri, JWT, `@PreAuthorize`)

**Derinlik:** yüksek (satır satır). Güvenlik zinciri, JWT doğrulama akışı, 401/403 JSON köprüsü ve metot güvenliği ayrıntılı olarak incelenmiştir.
**Dosyalar:** `config/SecurityConfig.java`, `config/JwtFilter.java`, `config/RestAuthenticationEntryPoint.java`, `config/RestAccessDeniedHandler.java`, `service/JwtService.java`, `service/CustomUserDetailsService.java`, `model/UserPrincipal.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Uygulama bir şirket binasıysa:
- **`SecurityConfig`** bina güvenlik yönetmeliğidir: "Lobiye (`/api/auth/**`) ve vitrine (`GET /api/products/**`) herkes girebilir; arka ofislere yalnızca kartlı personel (`authenticated`) veya müdür (`ADMIN`) girebilir."
- **`JwtFilter`** kapıdaki kart okuyucudur: gelen kişinin yaka kartını (JWT) kontrol eder, geçerliyse kimliğini sisteme (`SecurityContext`) işler.
- **`RestAuthenticationEntryPoint` (401)** ve **`RestAccessDeniedHandler` (403)** kapı görevlisidir: kartı olmayanı veya yetkisi yetmeyeni standart bir JSON uyarısıyla geri çevirir.
- **`@PreAuthorize`** ise bina içindeki oda kapılarının şifresidir (URL kuralından sonra ikinci savunma hattı).

---

## 2. Kavramlar

### 2.1 Kimlik Doğrulama (Authentication) vs Yetkilendirme (Authorization)
- **Authentication (401 Unauthorized):** "Sen kimsin?" — Token yoksa, süresi dolmuşsa veya imza geçersizse.
- **Authorization (403 Forbidden):** "Senin buraya yetkin var mı?" — Kimlik doğrulandı (`USER`), ancak yalnızca `ADMIN`'e açık bir uca erişilmeye çalışılıyor.

### 2.2 Stateless (Durumsuz) Oturum ve CSRF
- Geleneksel web sitelerinde sunucu bellekte `HttpSession` tutar ve tarayıcıya session cookie'si verir. Bu projede `SessionCreationPolicy.STATELESS` (`SecurityConfig.java:59`) kullanılır: sunucu oturum tutmaz, istemci her istekte `Authorization: Bearer <token>` gönderir.
- **CSRF neden kapalı?** (`SecurityConfig.java:41`): CSRF saldırısı tarayıcının cookie'leri otomatik göndermesine dayanır. Bearer token `Authorization` başlığında taşındığı için tarayıcı tarafından otomatik gönderilmez; bu nedenle stateless REST API'lerde CSRF kapatılır.

### 2.3 JWT (JSON Web Token) Yapısı ve HS256 İmzası
Bir JWT üç parçadan oluşur (`header.payload.signature`, noktayla ayrılmış Base64Url metin):
1. **Header:** Algoritma bilgisi (HS256).
2. **Payload (Claims):** `sub` (kullanıcı adı), `iat` (üretim zamanı), `exp` (son kullanma zamanı). **Dikkat:** Payload şifreli değildir, Base64 çözüldüğünde herkes okuyabilir. Bu yüzden token içine şifre gibi gizli veri konmaz.
3. **Signature:** `HMAC-SHA256(header + "." + payload, secretKey)`. İstemci `sub` alanını değiştirirse imza tutmaz ve sunucu reddeder.

### 2.4 BCrypt ile Şifre Özetleme
Şifreler düz metin veya geri döndürülebilir şifreleme ile değil, tek yönlü **BCrypt** hash algoritmasıyla saklanır (`BCryptPasswordEncoder(12)`, `SecurityConfig.java:34`). `12` maliyet faktörüdür ($2^{12} = 4096$ tur); her doğrulamayı bilinçli olarak yavaşlatarak kaba kuvvet (brute-force) kırmayı zorlaştırır.

### 2.5 Filtre Zinciri vs Spring MVC (`DispatcherServlet`)
Spring Security filtreleri, `DispatcherServlet`'ten (dolayısıyla Controller ve `@RestControllerAdvice`'tan) **önce** çalışır. Bu yüzden filtre katmanında oluşan 401/403 hataları kendiliğinden `GlobalExceptionHandler`'a düşmez; araya `HandlerExceptionResolver` köprüsü konur.

---

## 3. Kod turu (satır satır)

### 3.1 `SecurityConfig.java`

| Satır | Kod / Anotasyon | Ne yapıyor, neden böyle, olmasaydı ne olurdu |
|---|---|---|
| `:19-22` | `@Configuration`, `@EnableMethodSecurity`, `@EnableWebSecurity` | Güvenlik zincirini ve `@PreAuthorize` desteğini açar. `@EnableMethodSecurity` olmasaydı controller'lardaki `@PreAuthorize("hasRole('ADMIN')")` anotasyonları **sessizce görmezden gelinirdi** (yetkisiz kullanıcılar admin uçlarına girerdi!). |
| `:29-30` | `@Value("${springdoc.swagger-ui.enabled:false}")` | Swagger'ın açık olup olmadığını okur; varsayılan `false`. |
| `:32-35` | `passwordEncoder()` → `BCryptPasswordEncoder(12)` | Şifre hash'leme bean'i. Hem kayıt sırasında (`AuthService`) hem giriş doğrulamasında (`AuthenticationManager`) kullanılır. |
| `:41` | `.csrf(csrf -> csrf.disable())` | Stateless JWT API olduğu için CSRF kapatılır; açık kalsaydı POST/PATCH/DELETE istekleri CSRF token olmadan 403 alırdı. |
| `:43-46` | `if (swaggerEnabled) { ... permitAll(); }` | Yalnızca `dev` profilinde Swagger URL'lerini açar; üretimde kapalı kalır. |
| `:48` | `.requestMatchers("/api/auth/**").permitAll()` | Login, register, refresh, logout uçları token'sız erişime açıktır. |
| `:49-50` | `GET /api/products/**` → `permitAll()`, ardından `/api/products/**` → `hasRole("ADMIN")` | **Sıra kritiktir!** Spring Security kuralları yukarıdan aşağıya değerlendirir ve ilk eşleşeni uygular. İki satırın yeri değişseydi `GET /api/products/**` da `ADMIN` isterdi. |
| `:51` | `.anyRequest().authenticated()` | Yukarıdakiler dışındaki tüm uçlar geçerli bir kimlik gerektirir ("fail-closed" / güvenli varsayılan). |
| `:54-56` | `.exceptionHandling(...)` | 403 (`RestAccessDeniedHandler`) ve 401 (`RestAuthenticationEntryPoint`) için JSON hata köprülerini bağlar. |
| `:58-59` | `SessionCreationPolicy.STATELESS` | Sunucu `HttpSession` oluşturmaz ve kullanmaz. |
| `:61` | `.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)` | `JwtFilter`'ı standart kullanıcı adı/şifre filtresinin önüne koyar; böylece her istekte önce JWT kontrol edilir. |
| `:65-68` | `authenticationManager(...)` | `AuthService.login`'de kullanıcı adı/şifre doğrulamasını tetiklemek için bean olarak dışa açılır. |

### 3.2 `JwtFilter.java` (`OncePerRequestFilter`)

`OncePerRequestFilter`, bir HTTP isteği boyunca filtrenin en fazla bir kez çalışmasını garanti eder.

| Satır | Ne yapıyor | Neden / Olmasaydı |
|---|---|---|
| `:37` | `request.getHeader("Authorization")` | İstek başlığından token bilgisini alır. |
| `:39-43` | `authHeader == null \|\| !authHeader.startsWith("Bearer ")` → `doFilter` ve `return` | Token yoksa bu filtre kimlik kurmadan zincire devam eder. Uç `permitAll` ise geçer; `authenticated` ise zincirin sonundaki yetkilendirme filtresi reddeder (401). |
| `:44` | `authHeader.substring(7)` | `"Bearer "` (7 karakter) önekini keser. |
| `:47` | `jwtService.extractUsername(token)` | Token'ı parse eder; burada JJWT imzayı ve son kullanma tarihini doğrular. Bozuksa/süresi dolmuşsa exception fırlatır ve `:70` catch'ine düşer. |
| `:49` | `username != null && SecurityContextHolder.getContext().getAuthentication() == null` | Bağlamda zaten kimlik yoksa (ör. testlerde `@WithMockUser`/`.with(user(...))` kullanılmamışsa) DB'den yükleme yapar. |
| `:51` | `userDetailsService.loadUserByUsername(username)` | **Her istekte veritabanına gider.** Böylece silinmiş veya rolü değişmiş bir kullanıcının eski access token'ı anında geçersiz kalır. |
| `:53` | `jwtService.isTokenValid(token, userDetails)` | Token içindeki `sub` ile DB'den gelen `username` eşleşiyor mu ve süresi geçmemiş mi diye kontrol eder. |
| `:54-60` | `UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities())` → `SecurityContextHolder...setAuthentication(authToken)` | 3 parametreli kurucu `authenticated = true` ayarlar. `SecurityContextHolder`'a yazıldığı anda Spring Security bu isteği "kimliği doğrulanmış" kabul eder ve controller'da `@AuthenticationPrincipal UserPrincipal` parametresi dolar. |
| `:62-65` | `if (userDetails instanceof UserPrincipal principal) { MDC.put("userId", ...); }` | Loglarda kullanıcı ID'sinin görünmesi için MDC'ye yazar (temizlenmesi `RequestIdFilter.java:42`'deki `MDC.clear()` ile yapılır — Modül 10). |
| `:70-73` | `catch (Exception e)` → `log.warn`, `SecurityContextHolder.clearContext()` | Hatalı/süresi dolmuş token durumunda filtre **istisnayı fırlatıp 500 üretmez**; bağlamı temizleyip `:74` ile zincire devam eder. Zincirin sonunda kimlik olmadığı için `RestAuthenticationEntryPoint` (401 JSON) devreye girer. |

### 3.3 `RestAuthenticationEntryPoint.java` ve `RestAccessDeniedHandler.java`

- **`RestAuthenticationEntryPoint.java:20-35`:** Kimlik doğrulama gerektiren uca kimliksiz/geçersiz token ile gelindiğinde çalışır. `:31`'de `WWW-Authenticate: Bearer` başlığını ekler, `:33`'te `resolver.resolveException(request, response, null, ex)` ile hatayı `GlobalExceptionHandler.handleAuthenticationRequired`'a (401 JSON) taşır.
- **`RestAccessDeniedHandler.java:18-28`:** Kimliği doğrulanmış ama yetkisi yetersiz (`USER` → `ADMIN` ucu) istekte çalışır. `:27`'de aynı `HandlerExceptionResolver` üzerinden `GlobalExceptionHandler.handleAccessDenied`'a (403 JSON) taşır.

### 3.4 `JwtService.java`

| Satır | Ne yapıyor | Önemli nokta |
|---|---|---|
| `:18-22` | `@Value("${jwt.secret}")` ve `@Value("${jwt.expiration}")` | Gizli anahtar ve geçerlilik süresi (900000 ms = 15 dk). |
| `:25-32` | `generateToken(UserDetails)` | `subject` (username), `issuedAt`, `expiration` ekler ve `getSignInKey()` ile imzalar. Rol bilgisi token'a yazılmaz; yetki DB'den gelir. |
| `:34-42` | `extractUsername`, `isTokenValid` | `sub` eşleşmesini ve `!isTokenExpired(token)` kontrolünü yapar. |
| `:58-64` | `extractAllClaims` | `Jwts.parser().verifyWith(getSignInKey()).build().parseSignedClaims(token).getPayload()`. `parseSignedClaims` imzasız (`alg=none`) token'ları da reddeder. |
| `:66-69` | `getSignInKey()` | Base64 anahtarı çözer ve `Keys.hmacShaKeyFor` ile HMAC-SHA anahtarı üretir. |

### 3.5 `CustomUserDetailsService.java` ve `UserPrincipal.java`

- **`CustomUserDetailsService.java:20-24`:** `userRepository.findByUsernameAndDeletedAtIsNull(username)` çağrısı yapar. **Açık bulgu doğrulaması:** Silinmiş kullanıcıları (`deletedAt != null`) kesin olarak filtreler; silinmiş kullanıcının hem girişi hem mevcut access token'ı reddedilir.
- **`UserPrincipal.java:15-65`:** `User` entity'sini Spring Security'nin `UserDetails` arayüzüne uyarlar:
  - `:20-22` `getAuthorities()`: `"ROLE_" + user.getRole().name()` döner. **`ROLE_` öneki zorunludur**, çünkü `hasRole("ADMIN")` otomatik olarak `"ROLE_ADMIN"` yetkisini arar.
  - `:35-52` `isAccountNonExpired`, `isAccountNonLocked`, `isCredentialsNonExpired`, `isEnabled`: hepsi `true` döner (hesap kilitleme burada değil, `LoginAttemptService` ile yapılır).
  - `:58-64` `getId()` ve `isAdmin()`: servislerde ve controller'larda sahiplik/yetki kontrolleri için kullanılır.

---

## 4. Akış (korumalı bir isteğin güvenlik zincirinden geçişi)

```text
HTTP İsteği (Authorization: Bearer <jwt>)
  │
  ▼
[1] JwtFilter.doFilterInternal
      ├─ Header yok / "Bearer " değil ──► kimlik kurmadan devam
      └─ Token var → JwtService imza & süre doğrulaması
             ├─ Geçersiz / süresi dolmuş ──► SecurityContext temizle → devam
             └─ Geçerli → CustomUserDetailsService (DB: deleted_at IS NULL)
                    └─ SecurityContext'e Authentication + MDC'ye userId yaz → devam
  │
  ▼
[2] AuthorizationFilter (SecurityConfig URL kuralları)
      ├─ Kimlik yok + korunan URL ──► RestAuthenticationEntryPoint ──► 401 JSON
      ├─ Kimlik var + rol yetersiz ──► RestAccessDeniedHandler ──────► 403 JSON
      └─ Geçti ──► DispatcherServlet ──► @PreAuthorize (AOP proxy) ──► Controller
```

---


