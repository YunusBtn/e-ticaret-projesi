# 00 — Proje Haritası (trendyol)

> Bu dosya eğitim serisinin girişidir; proje kaynak kodunu değiştirmeden okuma ve analiz yoluyla hazırlanmıştır.
> Sürümler `pom.xml`'den okunmuştur: Spring Boot **4.1.1** (`pom.xml:8`), Java **21** (`pom.xml:30`), MapStruct **1.6.3** (`pom.xml:32`), jjwt **0.12.6** (`pom.xml:36`), springdoc **3.0.1** (`pom.xml:98`). Diğer bağımlılıkların (Hibernate, Flyway, Testcontainers, Caffeine) sürümlerini Spring Boot yönettiği için `pom.xml`'de yer almaz; çözümleme sürümleri ⚠️ doğrulanmalı (build komutu çalıştırılmadan doğrulama yapılmamıştır).
> `.env` dosyası güvenlik gereği açılmamıştır; gereken değişkenler `.env.example` ve `compose.yaml` üzerinden incelenmiştir.

---

## 1. Projenin amacı

"trendyol", bir e-ticaret sitesinin arka yüzünü (backend) oluşturan bir **REST API**'dir (HTTP üzerinden JSON konuşan servis). Kullanıcı kayıt olur / giriş yapar, ürünleri listeler, sipariş verir, siparişi öder ve iptal edebilir. Yönetici (ADMIN) ürün ve kullanıcı yönetir, siparişi kargoya verir. Güvenlik tarafında **JWT access token + rotasyonlu refresh token**, brute force koruması ve "başkasının kaynağını 404 ile gizleme" gibi gerçek dünya önlemleri vardır. Veritabanı PostgreSQL'dir, şema **Flyway** migration'ları ile yönetilir (V1–V5). Uygulama Docker ile (`Dockerfile` + `compose.yaml`) çalıştırılabilir. Kod; birim testleri, `@WebMvcTest` HTTP testleri ve Testcontainers altyapısıyla desteklenir.

---

## 2. Katmanlar ve paketler (kök paket: `com.yunus`)

| Paket / Klasör | Görevi (tek cümle) |
|---|---|
| `com.yunus` (`TrendyolApplication.java`) | Uygulamanın giriş noktası; entity ve repository paketlerini açıkça tarar (`:9-10`). |
| `config` | Güvenlik zinciri, filtreler (JWT, requestId), Swagger, auditing ve açılışta çalışan bileşenler (admin oluşturma, test verisi). |
| `controller` | HTTP isteklerini karşılar, DTO'yu doğrular, işi servise devreder; iş kuralı içermez. |
| `service` | İş kuralları ve transaction sınırları burada; JWT, refresh token, brute force koruması da burada. |
| `repository` | Spring Data JPA arayüzleri; veritabanı sorguları. |
| `entity` | Tabloların Java karşılığı (`User`, `Order`, `Product`…) + ortak `BaseEntity` (createdAt/updatedAt). |
| `enums` | Sabit değer kümeleri: `Role`, `OrderStatus` (durum makinesi), `PaymentStatus`, `PaymentMethod`, `NotificationType`. |
| `dto` | İstemciyle konuşan veri taşıyıcıları (`*Request`, `*Response`); entity'yi dışarı sızdırmamak için. |
| `mapper` | MapStruct arayüzleri; entity ↔ DTO dönüşümünü derleme zamanında üretir. |
| `exception` | `BusinessException`, `ErrorType` ve `GlobalExceptionHandler`: tüm hataları tek biçimli JSON'a çevirir. |
| `model` | `UserPrincipal`: Spring Security'nin "giriş yapmış kullanıcı" modeli (`User` entity'sini sarar). |
| `util` | `PageableValidator`: sıralama alanlarını beyaz listeyle doğrular. |
| `resources/db/migration` | Flyway SQL dosyaları V1–V5 (şemanın tarihçesi). |
| `resources/*.properties` | Yapılandırma: `application.properties`, `application-dev.properties`. |
| `src/test` | Birim testleri, HTTP/güvenlik testleri, Testcontainers altyapısı (`support`), ayrıca `learning` alıştırmaları. |
| Kök dosyalar | `pom.xml`, `Dockerfile`, `compose.yaml`, `.dockerignore`, `.env.example`. |

---

## 3. Bir isteğin yolculuğu

Senaryo: **kullanıcı login olur → sonra sipariş verir.**

### 3.1 Login — `POST /api/auth/login`

```text
İstemci ──HTTP──► [1] RequestIdFilter            (config/RequestIdFilter.java:27-45)
                      X-Request-Id üretir/okur, MDC'ye koyar (:36), response header'a yazar (:37)
                  [2] Spring Security filtre zinciri (SecurityConfig.java:38-62)
                      └─ JwtFilter  (Authorization header yok → hemen geç, JwtFilter.java:39-43)
                      └─ yetki kuralı: "/api/auth/**" → permitAll (SecurityConfig.java:48)
                  [3] AuthController.login            (controller/AuthController.java:33-38)
                      @Valid LoginRequest doğrulanır
                  [4] AuthService.login               (service/AuthService.java:68-90)
                      ├─ LoginAttemptService.isBlocked(username)   → bellek içi Caffeine (:72)
                      ├─ AuthenticationManager.authenticate(...)   (:77)
                      │    └─ CustomUserDetailsService.loadUserByUsername (CustomUserDetailsService.java:20-24)
                      │         └─ UserRepository.findByUsernameAndDeletedAtIsNull ──► tablo: users
                      │    └─ BCrypt şifre karşılaştırması (PasswordEncoder, SecurityConfig.java:33-35)
                      ├─ hata → loginAttemptService.recordFailure (:80) ; başarı → recordSuccess (:84)
                      └─ buildAuthResponse (:110-119)
                           ├─ JwtService.generateToken      → access token (15 dk)
                           └─ RefreshTokenService.createForLogin
                                └─ RefreshTokenRepository.save ──► tablo: refresh_tokens (yalnızca HASH)
                  [5] 200 OK + { token, refreshToken, username, message }
                  [6] RequestIdFilter finally → MDC.clear()  (:41-43)
```

### 3.2 Sipariş — `POST /api/orders/create` (Bearer token ile)

```text
İstemci ──HTTP + "Authorization: Bearer <access token>"──►
                  [1] RequestIdFilter                 (requestId → MDC)
                  [2] Spring Security filtre zinciri
                      └─ JwtFilter.doFilterInternal    (config/JwtFilter.java:31-75)
                           ├─ token'ı header'dan ayıkla (:44)
                           ├─ JwtService.extractUsername  (imza + süre doğrulanır, JwtService.java:34-36)
                           ├─ CustomUserDetailsService.loadUserByUsername ──► users (her istekte DB'ye gider)
                           ├─ JwtService.isTokenValid (:53)
                           ├─ SecurityContext'e Authentication konur (:54-60)
                           └─ MDC.put("userId", ...)    (:62-64)
                      └─ yetki kuralı: anyRequest().authenticated() (SecurityConfig.java:51)
                  [3] OrderController.createOrder       (controller/OrderController.java:29-36)
                      @Valid OrderRequest + @AuthenticationPrincipal UserPrincipal
                  [4] OrderServiceImpl.createOrder  @Transactional  (service/OrderServiceImpl.java:39-79)
                      ├─ UserRepository.findById(principal.getId())          ──► users
                      ├─ her kalem için ProductServiceImpl.decreaseStockAndGetProduct (:56)
                      │     (ProductServiceImpl.java:89-103)
                      │     ├─ ProductRepository.findByIdAndDeletedAtIsNull  ──► products
                      │     ├─ stok yetersizse → BusinessException(INSUFFICIENT_STOCK) → 409
                      │     └─ stok düş + save  (@Version ile eşzamanlılık koruması)
                      ├─ OrderItem.unitPrice = product.getPrice()  (fiyat DB'den, istemciden DEĞİL, :65)
                      ├─ toplam hesapla (BigDecimal, :71) → order.setTotalPrice (:74)
                      └─ OrderRepository.save(order) ──► orders + order_items (cascade ALL, Order.java:31)
                           (Order yeni olduğu için persist → @PrePersist ile createdAt/updatedAt burada dolar;
                            OrderItem BaseEntity'den türemediği için auditing'e girmez)
                  [5] OrderMapper.toResponse → 201 Created + OrderResponse
                  [6] transaction commit: bekleyen değişiklikler flush edilir, sonra COMMIT.
                      DÜZELTME (Modül 03): createdAt/updatedAt COMMIT anında DEĞİL, JPA lifecycle callback'leriyle dolar:
                        • yeni kayıt → @PrePersist (touchForCreate): save() → persist anında, INSERT'ten hemen önce
                          (IDENTITY olduğu için INSERT, commit'i beklemeden save() sırasında çalışır → [4]'te olur)
                        • var olan kayıt → @PreUpdate (touchForUpdate): flush anında, UPDATE'ten hemen önce
                          (flush çoğu zaman commit'te olur ama sorgu öncesi otomatik flush ile daha erken de olabilir)
                  [7] MDC.clear()

Hata olursa (herhangi bir adımda):
   BusinessException ──► GlobalExceptionHandler.handleBusinessException (exception/GlobalExceptionHandler.java:32-35)
   → ErrorResponse JSON { timestamp, status, error, message, path }
   Yetki/kimlik hatası (filtre aşamasında) ──► RestAuthenticationEntryPoint (401) / RestAccessDeniedHandler (403)
   → ikisi de HandlerExceptionResolver üzerinden aynı GlobalExceptionHandler'a düşer.
```

> **Not (⚠️ doğrulanmalı):** `RequestIdFilter`'ın `@Order(HIGHEST_PRECEDENCE)` (`:18`) ile Spring Security zincirinden *önce* çalışması beklenir; Boot 4'te Security filtresinin varsayılan sırası dokümantasyondan ayrıca doğrulanmalıdır.

---

## 4. Veritabanı şekli (V1–V5'ten)

```text
users ──< orders ──< order_items >── products
  │          └──1:1── payments
  ├──< notifications
  └──< refresh_tokens   (family_id ile aileler)
```

Şema adı: `trendyol` (`application.properties:16,18`). `ddl-auto=validate` (`:15`): Hibernate tabloyu yaratmaz, yalnızca entity ile şema uyumunu **doğrular**; şemayı Flyway kurar.

---

## 5. Öğrenme modülleri (12 modül, temelden ileriye)

Zorluk: ⭐ kolay · ⭐⭐ orta · ⭐⭐⭐ zor.

| # | Modül | Dosyalar | Öğrenilecek kavramlar | İlgili testler | Zorluk |
|---|---|---|---|---|---|
| 01 | **Yapılandırma ve profiller** | `pom.xml`, `application.properties`, `application-dev.properties`, `.env.example`, `TrendyolApplication.java`, `src/test/resources/application-test.properties` | Maven bağımlılıkları, starter, profil (dev/test), ortam değişkeni (`${...}`), config'te sır yönetimi, `@SpringBootApplication`, `@EntityScan` | `TrendyolApplicationTests` (context yükleme) | ⭐ |
| 02 | **Veritabanı ve Flyway** | `db/migration/V1…V5`, ilgili `spring.jpa/flyway` ayarları | Migration, şema versiyonlama, `ddl-auto=validate`, CHECK/UNIQUE/FK, NUMERIC(10,2), index, geri dönülmez migration | `DatabaseMigrationTest` | ⭐⭐ |
| 03 | **Entity, auditing, soft delete, @Version, repository** | `entity/*`, `enums/*`, `repository/*`, `config/JpaAuditingConfig` | `@Entity`, ilişkiler (LAZY, cascade), `BaseEntity`, `@CreatedDate`, soft delete (`deletedAt`), optimistic lock (`@Version`), pessimistic lock (`FOR UPDATE`), `@EntityGraph`, `@Modifying @Query` | `OrderStatusTest`, `DatabaseMigrationTest` | ⭐⭐⭐ |
| 04 | **DTO, MapStruct, doğrulama ve hata yönetimi** | `dto/*`, `mapper/*`, `exception/*` | DTO neden var, Bean Validation (`@Valid`), MapStruct+Lombok birlikte, `ErrorType`, `BusinessException`, `@RestControllerAdvice`, tutarlı hata JSON'u | `OrderControllerHttpTest` (hata sözleşmesi) | ⭐⭐ |
| 05 | **Güvenlik altyapısı** | `config/SecurityConfig`, `JwtFilter`, `RestAuthenticationEntryPoint`, `RestAccessDeniedHandler`, `service/JwtService`, `CustomUserDetailsService`, `model/UserPrincipal` | Filter chain, stateless, CSRF, JWT yapısı (HS256 imzası), `UserDetails`, `@PreAuthorize`, 401 vs 403, BCrypt | `OrderControllerSecurityTest`, `OrderControllerJwtTest`, `OrderControllerMethodSecurityTest` | ⭐⭐⭐ |
| 06 | **Kimlik doğrulama akışları** | `controller/AuthController`, `service/AuthService`, `RefreshTokenService`, `LoginAttemptService`, `entity/RefreshToken`, `RefreshTokenRepository` | Register/login/refresh/logout, refresh token rotasyonu, token ailesi (family), reuse detection, SHA-256 hash, atomik `UPDATE … WHERE`, brute force koruması, Caffeine | `RefreshTokenServiceTest`, `LoginAttemptServiceTest` | ⭐⭐⭐ |
| 07 | **İş servisleri I: ürün ve sipariş** | `service/ProductServiceImpl`, `OrderServiceImpl`, `OrderService`, `enums/OrderStatus` | `@Transactional`, durum makinesi, fiyatın DB'den alınması, stok düşme/iade, enumeration koruması (404), admin "okuma sahibi" kuralı | `OrderServiceImplTest`, `OrderStatusTest` | ⭐⭐⭐ |
| 08 | **İş servisleri II: ödeme, kullanıcı, bildirim** | `service/PaymentServiceImpl`, `UserServiceImpl`, `NotificationServiceImpl` | Ödeme kontrol sırası, çift ödeme (UNIQUE), soft delete + anonimleştirme, son yönetici koruması, `noRollbackFor`, bildirim sahipliği | `PaymentServiceImplTest`, `UserServiceImplTest` | ⭐⭐⭐ |
| 09 | **Controller'lar, sayfalama, Swagger** | `controller/*`, `util/PageableValidator`, `dto/common/PageResponse`, `config/SwaggerConfig` | REST tasarımı, `@PathVariable/@RequestParam`, `@AuthenticationPrincipal`, `Pageable`, sıralama beyaz listesi, OpenAPI/springdoc, `open-in-view=false` | `OrderControllerHttpTest` | ⭐⭐ |
| 10 | **Loglama/MDC ve başlangıç bileşenleri** | `config/RequestIdFilter`, `logging.pattern.level` (`application.properties:33`), `AdminDataInitializer`, `TestDataSeeder` | MDC (log'a istek bağlamı koyma), correlation id, ThreadLocal, `CommandLineRunner`, `@ConditionalOnProperty`, bootstrap admin | `DatabaseMigrationTest` (admin kontrolü) | ⭐⭐ |
| 11 | **Testler** | `src/test/**` (tamamı) | Birim vs dilim (slice) vs entegrasyon testi, Mockito, AssertJ, `@WebMvcTest`, MockMvc, Testcontainers, `@ServiceConnection` | hepsi | ⭐⭐ |
| 12 | **Docker** | `Dockerfile`, `compose.yaml`, `.dockerignore` | Multi-stage build, layered jar, root olmayan kullanıcı, healthcheck, `depends_on`, volume | — (`DatabaseMigrationTest` PG18'i kanıtlar) | ⭐⭐ |

**Önerilen sıra neden böyle?** Önce ortam (01) ve veri (02-03), sonra dış dünyayla konuşan katman (04), sonra güvenlik (05-06), sonra bu temeller üstüne kurulan iş mantığı (07-08), sonra HTTP yüzü (09), en son işletme konuları (10-12). Böylece her modül, önceki modüllerde ele alınan kavramlara dayanır.

### Test sınıfı → modül eşlemesi (test envanteri)

| Test sınıfı | `@Test` sayısı | Türü | Modül |
|---|---|---|---|
| `TrendyolApplicationTests` | 1 | `@SpringBootTest` | 01 |
| `DatabaseMigrationTest` (+`AbstractIntegrationTest`, `PostgreTestcontainersConfig`) | 3 | Testcontainers entegrasyon | 02, 10, 11 |
| `OrderStatusTest` | 3 | birim | 03, 07 |
| `OrderControllerHttpTest` | 18 | `@WebMvcTest` | 04, 09 |
| `OrderControllerSecurityTest` | 11 | `@WebMvcTest` | 05 |
| `OrderControllerJwtTest` | 11 | `@WebMvcTest` (gerçek JWT) | 05 |
| `OrderControllerMethodSecurityTest` | 4 | `@WebMvcTest` | 05 |
| `RefreshTokenServiceTest` | 11 | birim | 06 |
| `LoginAttemptServiceTest` | 4 | birim | 06 |
| `OrderServiceImplTest` | 19 | Mockito birim | 07 |
| `PaymentServiceImplTest` | 11 | Mockito birim | 08 |
| `UserServiceImplTest` | 11 | Mockito birim | 08 |
| `learning/*` (BiletDurumu, IndirimHesaplayici, KuponServisi, Sepet) | 2+2+3+4 | alıştırma | 11 (projeyle ilgisiz, öğrenme amaçlı) |

> **Güncelleme Notu:** Eğitim serisi ilerlerken projeye **V6 (`V6__kullanici_kimlikleri.sql`)**, **OAuth2 giriş/exchange akışı** (`OAuth2AccountService`, `OAuth2ExchangeCodeService`, `OAuth2LoginSuccessHandler/FailureHandler`, `UserIdentity`), **`AuthService` arayüzü + `AuthServiceImpl`**, **`EmailNormalizer`**, **şifre değiştirme (`PUT /api/users/me/password`)** ve **`GercekVeritabaniTest` / `BusinessExceptionTest` / `ProductServiceImplTest`** testleri eklenmiştir. İlgili modüller (Modül 08, 09, 10, 11) bu güncel duruma göre yazılmıştır.

---

## 6. Dikkat edilecek açık bulgular — ilk gözlemler

Bilinen açık bulgulara ilişkin ilk gözlemler aşağıdadır. Kesin değerlendirmeler ilgili modülde satır satır incelenerek yapılır.

| Bulgu | İlk gözlem | Modül |
|---|---|---|
| `BusinessException` detay mesajı | **ÇÖZÜLDÜ (sonradan güncellendi):** `BusinessException.java:16-18` artık `detail` boş değilse `errorType.getMessage() + ": " + detail` biçimini kullanıyor ve `BusinessExceptionTest` ile test ediliyor. | 04 |
| `CustomUserDetailsService` silinmiş kullanıcıyı filtreliyor mu | **Evet**: `findByUsernameAndDeletedAtIsNull` (`CustomUserDetailsService.java:21`). Ek olarak refresh yolunda da kontrol var (`RefreshTokenService.java:55`). | 05, 06 |
| MDC `userId` temizleniyor mu | `JwtFilter.java:63` ekliyor; kendisi silmiyor. Ama `RequestIdFilter.java:41-43` `finally` içinde `MDC.clear()` çağırıyor (tüm anahtarları siler). Yani temizleniyor, fakat bu **dış filtreye bağımlı** bir garanti. | 10 |
| `LoginAttemptService` büyük/küçük harf ve kilit uzaması | Anahtar `username` olduğu gibi kullanılıyor (`:22,:30`) → `Ali` ≠ `ali`. `expireAfterWrite` (`:17`) her `merge` yazımında süreyi yeniler (`:30`) → kilit süresi her hatalı denemede uzar. | 06 |

### Ek gözlemler (öneri olarak, ilgili modülde detaylanacak)

- ~~`PaymentMethod` enum'unda `PayTR` vardı~~ **ÇÖZÜLDÜ (Modül 02'de doğrulandı):** `PayTR` enum'dan kaldırıldı; `PaymentMethod.java:4` artık `CREDIT_CARD, BANK_TRANSFER` ve V1'deki CHECK kısıtıyla (`V1__baslangic_semasi.sql:59`) birebir aynı. Projede (kod, test, DTO, Swagger, migration) başka `PayTR` kalıntısı yok; yalnızca bu harita dosyasındaki tarihçe notu anıyordu. Ders: enum'a değer eklemek, DB'deki CHECK kısıtı için yeni bir Flyway migration gerektirir (Modül 02).
- `AuthServiceImpl.register` içinde `token` değişkeni üretiliyor ama kullanılmıyor, ayrıca gereksiz bir `loadUserByUsername` çağrısı var (`AuthService.java:60-62`); sonra `buildAuthResponse` zaten yeni token üretiyor (`:64`). → Modül 06 (fazlalık).
- `.env.example` içindeki `JWT_SECRET` gerçek bir anahtar gibi uzun/rastgele görünüyor ve `=` çevresinde boşluk var (`.env.example:6`). Örnek dosyada gerçekten kullanılan bir sır olmamalı. → Modül 01.
- `TestDataSeeder` seed şifresini logluyor (`TestDataSeeder.java:79`) — bilinçli erteleme (Faz 9 Observability kapsamında ele alınacak).
- `application.properties:7` `jwt.expiration` için varsayılan değer yok (refresh için var, `:30`) → ortam değişkeni eksikse uygulama açılmaz. → Modül 01.

---

## 7. Sözlük ve ilerleme

- Terimler `docs/egitim/sozluk.md` dosyasında alfabetik olarak biriktirilir.
- Her modül dosyası `docs/egitim/NN-modul-adi.md` adıyla düzenlenir.
- Her modül bağımsız olarak okunabilir; bölümler birbirinin üzerine inşa edilecek şekilde sıralanmıştır.
