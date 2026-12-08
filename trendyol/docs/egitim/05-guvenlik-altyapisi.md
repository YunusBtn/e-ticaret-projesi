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
| `:32-35` | `passwordEncoder()` → `BCryptPasswordEncoder(12)` | Şifre hash'leme bean'i. Hem kayıt sırasında (`AuthServiceImpl`) hem giriş doğrulamasında (`AuthenticationManager`) kullanılır. |
| `:41` | `.csrf(csrf -> csrf.disable())` | Stateless JWT API olduğu için CSRF kapatılır; açık kalsaydı POST/PATCH/DELETE istekleri CSRF token olmadan 403 alırdı. |
| `:43-46` | `if (swaggerEnabled) { ... permitAll(); }` | Yalnızca `dev` profilinde Swagger URL'lerini açar; üretimde kapalı kalır. |
| `:48` | `.requestMatchers("/api/auth/**").permitAll()` | Login, register, refresh, logout uçları token'sız erişime açıktır. |
| `:49-50` | `GET /api/products/**` → `permitAll()`, ardından `/api/products/**` → `hasRole("ADMIN")` | **Sıra kritiktir!** Spring Security kuralları yukarıdan aşağıya değerlendirir ve ilk eşleşeni uygular. İki satırın yeri değişseydi `GET /api/products/**` da `ADMIN` isterdi. |
| `:51` | `.anyRequest().authenticated()` | Yukarıdakiler dışındaki tüm uçlar geçerli bir kimlik gerektirir ("fail-closed" / güvenli varsayılan). |
| `:54-56` | `.exceptionHandling(...)` | 403 (`RestAccessDeniedHandler`) ve 401 (`RestAuthenticationEntryPoint`) için JSON hata köprülerini bağlar. |
| `:58-59` | `SessionCreationPolicy.STATELESS` | Sunucu `HttpSession` oluşturmaz ve kullanmaz. |
| `:61` | `.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)` | `JwtFilter`'ı standart kullanıcı adı/şifre filtresinin önüne koyar; böylece her istekte önce JWT kontrol edilir. |
| `:65-68` | `authenticationManager(...)` | `AuthServiceImpl.login`'de kullanıcı adı/şifre doğrulamasını tetiklemek için bean olarak dışa açılır. |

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

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Yetki bilgisi | Her istekte DB'den (`loadUserByUsername`) | Rolü JWT claim'ine yazmak (tam stateless) | DB sorgusuz JWT daha hızlıdır ama kullanıcı silindiğinde/rolü değiştiğinde token süresi (15 dk) dolana kadar iptal edilemez. Burada güvenlik/anlık iptal tercih edilmiş. |
| JWT doğrulama | Özel `JwtFilter` + `jjwt` | `spring-boot-starter-oauth2-resource-server` | Resource Server standart OAuth2/OIDC (Keycloak, Auth0) entegrasyonunda yaygındır; özel JWT akışında `OncePerRequestFilter` + `jjwt` de çok yaygındır. |
| Filtre kaydı | `JwtFilter` `@Component` + `addFilterBefore` | `@Component` olmadan `@Bean` veya `FilterRegistrationBean.setEnabled(false)` | `@Component` hem Security zincirine hem servlet filtre zincirine eklenebilir; `OncePerRequestFilter` ikinci çalışmayı engellese de servlet kaydını kapatmak daha temizdir. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **`CustomUserDetailsService` silinmiş kullanıcıyı filtreliyor mu? (Açık bulgu)** | **Evet, filtreliyor (`CustomUserDetailsService.java:21`).** `findByUsernameAndDeletedAtIsNull` kullanıldığı için soft-delete edilmiş kullanıcıların hem yeni girişi hem de eski access token'ları `JwtFilter` aşamasında 401 ile reddedilir. | Doğrulandı; ek işlem gerekmez. |
| 2 | **Her istekte DB sorgusu (`JwtFilter.java:51`)** | Tasarım tercihi (güvenlik > performans). | Çok yüksek trafikte kullanıcı bilgisi kısa süreli (ör. Caffeine/Redis) önbelleğe alınabilir. |
| 3 | **Token iptali (logout / şifre değişimi)** | Access token 15 dk boyunca geçerlidir (logout yalnızca refresh token'ı iptal eder, Modül 06). | 15 dk kısa tutulduğu için standart kabul edilir; acil iptal için token blacklist gerekir. |
| 4 | **`JwtFilter` üzerinde `shouldNotFilter` yok** | `/api/auth/**` isteklerinde header yoksa hemen geçer (`:39-42`), ama yanlışlıkla gönderilmiş bir `Bearer` header'ı varsa doğrular. | Zararsız; istenirse `/api/auth/**` için `shouldNotFilter` eklenebilir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- **`JwtFilter` çift kayıt olasılığı:** `@Component` nedeniyle servlet konteyneri de filtreyi tanır; `OncePerRequestFilter` sayesinde istek başına bir kez çalışsa da `FilterRegistrationBean` ile servlet kaydını devre dışı bırakmak (`setEnabled(false)`) best practice'tir (⚠️ doğrulanmalı: Boot 4 varsayılan servlet filter kaydı).
- **Eksik:** `SecurityConfig` içinde CORS yapılandırması yok. Tarayıcı üzerinden farklı bir origin'den (ör. `localhost:3000` React/Vue frontend) istek atılacaksa CORS hatası alınır.
- **Eksik:** `JwtService` açılışta `jwt.secret` uzunluğunu doğrulamıyor; kısa anahtar hatası ilk token üretiminde ortaya çıkar (Modül 01'de de belirtildi).

---

## 8. İlgili testler

Bu modül projedeki **en iyi test edilmiş** katmanlardan biridir (`@WebMvcTest` ile 3 test sınıfı):

| Test sınıfı | Test sayısı | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|---|
| `OrderControllerSecurityTest` | 11 | Anonim → 401 JSON; `USER` → admin uçlarında 403; `ADMIN` → 200; `@AuthenticationPrincipal UserPrincipal`'ın servise doğru iletildiğini; `@WithMockUser` kullanılırsa `UserPrincipal` beklenirken `null` gelip 500 oluştuğunu (`:202-208`). | Gerçek JWT imzalama/doğrulama ve `JwtFilter` akışı (`JwtService` mock'lu). |
| `OrderControllerJwtTest` | 10 | Gerçek `JwtService` ile: geçerli USER/ADMIN token'ları; `Bearer ` öneki yoksa 401; rastgele metin 401; başka anahtarla imzalanmışsa 401; süresi dolmuşsa 401; imzasız (`alg=none`) token 401; `UsernameNotFoundException` (silinmiş/yok kullanıcı) 401; kullanıcı adı uyuşmazlığı 401. | DB'deki `CustomUserDetailsService` sorgusu (mock'lu). |
| `OrderControllerMethodSecurityTest` | 4 | `@EnableMethodSecurity` açık olduğu için controller'ın bir AOP proxy olduğunu (`AopUtils.isAopProxy`), `@PreAuthorize` kontrolünün doğrudan metot çağrısında `AccessDeniedException` attığını ve `OrderController`'daki tüm uçların güvenlik envanterinin güncel olduğunu. | Diğer controller'ların (`UserController`, `ProductController`, `PaymentController`, `NotificationController`) güvenlik envanteri. |

---

## 9. Mülakat soruları

1. **401 Unauthorized ile 403 Forbidden farkı nedir?**
   401 kimliğin olmadığını/geçersiz olduğunu (kimlik doğrulama hatası), 403 kimliğin bilindiğini ama yetkinin yetmediğini (yetkilendirme hatası) belirtir.
2. **Spring Security filtresinde oluşan 401/403 hatası neden doğrudan `@RestControllerAdvice`'a düşmez?**
   Filtreler `DispatcherServlet`'ten önce çalışır. Bu projede `RestAuthenticationEntryPoint` ve `RestAccessDeniedHandler` içinde `HandlerExceptionResolver` kullanılarak hata MVC katmanındaki `GlobalExceptionHandler`'a yönlendirilir.
3. **Stateless JWT API'de CSRF neden kapatılır?**
   CSRF saldırısı tarayıcının cookie'leri otomatik göndermesinden yararlanır. JWT `Authorization: Bearer` başlığında taşındığı için tarayıcı tarafından otomatik eklenmez.
4. **JWT içindeki payload şifreli midir; neden şifre konmaz?**
   Hayır, yalnızca Base64Url kodludur ve herkes okuyabilir. İmza yalnızca verinin değiştirilmediğini doğrular, gizlilik sağlamaz.
5. **`@EnableMethodSecurity` kapatılırsa ne olur?**
   URL kuralları (`SecurityConfig`) çalışmaya devam eder ama controller/servis metotlarındaki `@PreAuthorize` anotasyonları hiç çalışmaz.

---

## 10. Kendini sına

1. `SecurityConfig.java:49` ve `:50` satırlarının sırası değiştirilirse (`requestMatchers("/api/products/**").hasRole("ADMIN")` önce yazılırsa) ne olur?
2. `JwtFilter` içinde geçersiz bir token geldiğinde neden `throw new BusinessException(...)` yapmak yerine `SecurityContextHolder.clearContext()` yapıp `filterChain.doFilter` çağrılmaktadır?
3. `UserPrincipal.getAuthorities()` içinde `"ROLE_"` öneki konmasaydı (`user.getRole().name()` dönülseydi) `hasRole("ADMIN")` çalışır mıydı?
4. Kullanıcı veritabanından soft-delete edildiğinde (`deletedAt` dolduğunda), 15 dakikalık access token'ı hâlâ geçerli görünse bile bir sonraki istekte neden 401 alır?
5. `@WithMockUser(roles = "USER")` ile `/api/orders/my` ucu çağrıldığında `OrderControllerSecurityTest` neden 500 beklemektedir?

---

## 11. Alıştırma

**Tahmin et, sonra dene (deneyden sonra değişiklikleri geri alın):**

1. `SecurityConfig.java:20` satırındaki `@EnableMethodSecurity` anotasyonunu geçici olarak yorum satırına alın.
2. **Önce yazılı tahmin edin:** `OrderControllerMethodSecurityTest` ve `OrderControllerSecurityTest` çalıştırıldığında hangileri kalır?
3. Testleri çalıştırıp sonucu gözlemleyin, ardından anotasyonu **geri açın**.

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"İstemci `Authorization: Bearer <token>` başlığıyla korumalı bir uca istek attığında `JwtFilter`, `CustomUserDetailsService`, `SecurityConfig` ve `RestAuthenticationEntryPoint`/`RestAccessDeniedHandler` hangi sırayla ve nasıl iş birliği yapar?"*

---

## Cevaplar

1. `/api/products/**` kuralı `GET /api/products/**` dahil tüm metotları yakalar ve herkes `ADMIN` rolüne zorlanır; herkese açık ürün listeleme/görüntüleme 401/403 alır.
2. Filtre aşamasında atılan istisnalar `GlobalExceptionHandler`'a ulaşmaz; bağlam temizlenip zincire devam edildiğinde Spring Security isteği kimliksiz görür ve `RestAuthenticationEntryPoint` aracılığıyla 401 JSON üretir.
3. Hayır. `hasRole("ADMIN")` arka planda `"ROLE_ADMIN"` yetkisini arar; önek yoksa `403 Forbidden` alınır.
4. `JwtFilter.java:51` her istekte `CustomUserDetailsService.loadUserByUsername` çağırır ve `findByUsernameAndDeletedAtIsNull` (`CustomUserDetailsService.java:21`) silinmiş kullanıcıyı bulamadığı için `UsernameNotFoundException` fırlatır → `JwtFilter` catch bloğu bağlamı temizler → 401 döner.
5. `@WithMockUser` Spring'in varsayılan `User` nesnesini koyar (`UserPrincipal` değil); `@AuthenticationPrincipal UserPrincipal principal` eşleşmediği için `null` gelir ve serviste `NullPointerException` (500) oluşur (`OrderControllerSecurityTest.java:204-207`).
