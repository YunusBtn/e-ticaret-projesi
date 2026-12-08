# Modül 06 — Kimlik Doğrulama Akışları (Login, Refresh Rotasyonu, Logout, Brute Force)

**Derinlik:** yüksek (satır satır). Kayıt, giriş, refresh token rotasyonu/aile iptali, `@Transactional(noRollbackFor)` inceliği ve brute force koruması ayrıntılı olarak incelenmiştir.
**Dosyalar:** `controller/AuthController.java`, `service/AuthService.java`, `service/RefreshTokenService.java`, `service/LoginAttemptService.java`, `entity/RefreshToken.java`, `repository/RefreshTokenRepository.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Modül 05 bina kapısındaki kart okuyucuydu; Modül 06 ise **kart basım ve güvenlik merkezidir**:
- **Access token (15 dk):** Bina içinde dolaşmak için verilen **günlük yaka kartı**.
- **Refresh token (7 gün):** Yaka kartı süresi bitince yenisini almaya yarayan, **tek kullanımlık özel kupon**.
- **Token rotasyonu ve aile (family):** Her yeni kupon kullanıldığında eskisi yırtılır ve aynı seri numaralı (aile) yeni bir kupon verilir. Eğer **yırtılmış (kullanılmış) bir kupon** tekrar gişeye gelirse, biri kuponu kopyalamış demektir → o ailenin **bütün kuponları** anında iptal edilir.
- **Brute force koruması (`LoginAttemptService`):** Kapı şifresini 5 kez yanlış girenin girişini 15 dakika kilitleyen sayaçtır.

---

## 2. Kavramlar

### 2.1 Neden iki token? (Access Token + Refresh Token)
- Access token kısa ömürlüdür (15 dk); çalınsa bile saldırganın hareket penceresi dardır.
- Kullanıcı her 15 dakikada bir şifre girmesin diye uzun ömürlü (7 gün) refresh token verilir.
- Refresh token yalnızca `/api/auth/refresh` ucuna gönderilir ve veritabanında izlenir; böylece sunucu istediği an oturumu kapatabilir (revoke).

### 2.2 Refresh Token Rotasyonu, Aile (Family) ve Yeniden Kullanım Tespiti (Reuse Detection)
- **Rotasyon:** Her `/refresh` isteğinde gelen refresh token **kullanıldı** (`used_at`) işaretlenir ve yerine yenisi üretilir.
- **Aile (`family_id`):** Her login yeni bir UUID aile kimliği başlatır. Aynı oturumun yenilenen tüm token'ları aynı `family_id`'yi taşır. Farklı cihazlardan yapılan girişler farklı ailelere sahiptir; bir cihazdan çıkış diğerini kapatmaz.
- **Çalınmış token tespiti (Replay / Reuse):** Saldırgan kullanıcının refresh token'ını çalıp yenilediğinde eski token `used_at` alır. Gerçek kullanıcı (veya tam tersi sırada saldırgan) o eski token'ı tekrar gönderdiğinde sunucu bunun **zaten kullanılmış** olduğunu görür ve o `family_id`'deki **tüm token'ları** iptal eder (`revoked_at`). Hem saldırgan hem gerçek kullanıcı düşer; gerçek kullanıcı yeniden şifreyle giriş yaparak güvende kalır.

### 2.3 Refresh Token Neden SHA-256 ile Hash'lenir (BCrypt değil)?
- Veritabanı sızarsa saldırgan ham refresh token'ları ele geçirmemelidir; bu yüzden yalnızca **hash** (`token_hash`) saklanır.
- **Neden BCrypt değil SHA-256?** BCrypt her çağrıda rastgele tuz (salt) ekler; bu yüzden `WHERE token_hash = ?` ile veritabanında doğrudan aranamaz. Kullanıcı şifreleri kısa/tahmin edilebilir olduğu için yavaş BCrypt gerekir; ancak 256-bit `SecureRandom` ile üretilen refresh token'da sözlük saldırısı imkânsızdır. Bu yüzden hızlı, deterministik ve indekslenebilir **SHA-256** standarttır.

### 2.4 Brute Force (Kaba Kuvvet) Saldırısı ve Koruması
Saldırganın bir hesabın şifresini saniyede yüzlerce denemeyle bulmaya çalışmasıdır. 5 başarısız denemeden sonra ilgili kullanıcı adı 15 dakika engellenir (`429 Too Many Requests`). Sayaç bu projede **Caffeine** bellek içi önbelleğinde tutulur.

---

## 3. Kod turu (satır satır)

### 3.1 `AuthController.java`

| Satır | Uç | Ne yapar |
|---|---|---|
| `:25-30` | `POST /api/auth/register` | `@Valid RegisterRequest` → `authService.register` → `201 Created` + `AuthResponse`. |
| `:33-38` | `POST /api/auth/login` | `@Valid LoginRequest` → `authService.login` → `200 OK` + `AuthResponse`. |
| `:40-43` | `POST /api/auth/refresh` | `@Valid RefreshRequest` → `authService.refresh` → `200 OK` + `AuthResponse`. |
| `:46-51` | `POST /api/auth/logout` | `@Valid RefreshRequest` → `authService.logout` → `204 No Content`. |

### 3.2 `AuthServiceImpl.java`

**`register(RegisterRequest)` (`:36-65`):**
- `:37-43` `existsByUsername` ve `existsByEmail` ile hızlı ön kontrol; doluysa `409 DUPLICATE_ENTRY`.
- `:45-50` `User` kurulur: şifre `passwordEncoder.encode(...)` ile BCrypt hash'lenir, rol sabit `Role.USER` verilir.
- `:55-59` `try { savedUser = userRepository.save(user); } catch (DataIntegrityViolationException e)`: iki eşzamanlı istek aynı kullanıcı adıyla ön kontrolü geçse bile DB `UNIQUE` kısıtı yakalar ve 500 yerine `409 DUPLICATE_ENTRY` döner.
- `:60-62` **Fazlalık:** `userDetailsService.loadUserByUsername(savedUser.getUsername())` ve `String token = jwtService.generateToken(userDetails)` satırları gereksiz bir DB SELECT sorgusu atar ve üretilen `token` hiç kullanılmaz; `:64` `buildAuthResponse` zaten yeni access ve refresh token üretir.

**`login(LoginRequest)` (`:68-90`):**
- `:72-73` `if (loginAttemptService.isBlocked(username)) throw new BusinessException(ErrorType.TOO_MANY_REQUESTS);` → Kilit kontrolü **şifre doğrulamasından önce** yapılır. Böylece kilitli hesapta pahalı BCrypt işlemi bile çalışmaz.
- `:76-82` `authenticationManager.authenticate(...)`: `CustomUserDetailsService` üzerinden silinmemiş kullanıcıyı bulur ve BCrypt ile şifreyi doğrular. Herhangi bir `AuthenticationException` (`BadCredentialsException`, `UsernameNotFoundException`) oluşursa `:80` `recordFailure(username)` çalışır ve `:81` `throw e;` ile istisna `GlobalExceptionHandler.handleAuthFailure`'a (401) bırakılır.
- `:84` Başarılı girişte `loginAttemptService.recordSuccess(username)` sayacı temizler.
- `:86-87` `auth.getPrincipal()` `UserPrincipal`'a çevrilir ve `buildAuthResponse` ile access + refresh token dönülür.

**`refresh` (`:93-104`) ve `logout` (`:106-108`):**
- `refresh`: `refreshTokenService.rotate(...)` ile eski token'ı tüketip yeni `(user, refreshToken)` çiftini alır, `jwtService.generateToken` ile yeni access token üretip `AuthResponse` döner.
- `logout`: doğrudan `refreshTokenService.logout(...)` çağırır.

### 3.3 `RefreshTokenService.java` (kritik sınıf)

| Satır | Kod | Ne yapıyor, neden böyle, olmasaydı ne olurdu |
|---|---|---|
| `:30` | `private static final SecureRandom SECURE_RANDOM = new SecureRandom();` | Kriptografik rastgele üreteç. `java.util.Random` kullanılsaydı sonraki token'lar tahmin edilebilirdi. |
| `:37` | `public record RotatedToken(User user, String refreshToken) {}` | Java record ile sade, immutable dönüş tipi. |
| `:39-42` | `createForLogin(User)` → `issue(user, UUID.randomUUID().toString())` | Her girişte **yeni bir `familyId`** açar. |
| `:45` | **`@Transactional(noRollbackFor = BusinessException.class)`** | **HAYATİ SATIR.** `BusinessException` bir `RuntimeException`'dır; Spring normalde `RuntimeException` atıldığında transaction'ı **rollback** eder. `:61`'de aile iptal edilip `:63`'te `BusinessException` atıldığında `noRollbackFor` **olmasaydı**, `revokeFamily` UPDATE'i geri alınır ve çalınmış token ailesi aktif kalırdı! |
| `:47-48` | `findByTokenHash(hash(rawToken)).orElseThrow(this::invalidToken)` | Ham token önce SHA-256'ya çevrilir, DB'de hash aranır (`@EntityGraph("user")` ile `user` birlikte gelir, `RefreshTokenRepository.java:15`). |
| `:53-57` | `revokedAt != null \|\| expiresAt.isBefore(now) \|\| user.getDeletedAt() != null` | İptal edilmiş, süresi dolmuş veya silinmiş kullanıcıya ait token reddedilir (401). **`usedAt` burada kontrol edilmez** — çünkü kullanılmış token `:60`'a gidip aile iptalini tetiklemelidir. |
| `:60-64` | `if (refreshTokenRepository.markUsed(token.getId(), now) == 0)` | `RefreshTokenRepository.java:19-20`: `UPDATE ... SET used_at=:now, updated_at=:now WHERE id=:id AND used_at IS NULL AND revoked_at IS NULL`. **Atomik koşullu UPDATE:** Token zaten kullanılmışsa veya iki paralel istek aynı anda yarışıyorsa yalnızca biri `1`, diğeri `0` döner. `0` alan dal `:61` `revokeFamily` ile tüm aileyi iptal eder, `:62` `log.warn` yazar, `:63` `invalidToken()` fırlatır. |
| `:66-67` | `String newRaw = issue(token.getUser(), token.getFamilyId());` | **Aynı `familyId`** ile yeni token üretilir, hash'i DB'ye kaydedilir, ham hali istemciye döner. |
| `:70-74` | `logout(String rawToken)` | Hash varsa `revokeFamily` ile o oturumun tüm ailesini iptal eder; yoksa sessizce geçer (idempotent ve token varlığını sızdırmaz). |
| `:76-79` | `revokeAllForUser(Long userId)` | Kullanıcının **tüm cihazlardaki** tüm ailelerini iptal eder (`UserServiceImpl.java:150` kullanıcı silinirken çağırır). |
| `:93-97` | `generateRawToken()` | 32 byte (256 bit) rastgele veri → padding'siz Base64Url (43 karakter). |
| `:99-106` | `hash(String raw)` | UTF-8 byte'larının SHA-256 özeti → 64 karakter hex (`HexFormat.of().formatHex`). |

> **Modül 03'ten hatırlatma (`clearAutomatically`):** `markUsed` ve `revokeFamily` `@Modifying @Query` olduğu için persistence context'i temizlemez; ancak `rotate` içinde bu çağrılardan sonra eski `token` entity'si tekrar okunup güncellenmediği (yalnızca yeni `RefreshToken` `save` edildiği) için bayat bellek sorunu oluşmaz.

### 3.4 `LoginAttemptService.java`

| Satır | Kod | Ne yapıyor / Dikkat noktası |
|---|---|---|
| `:13-14` | `MAX_FAILED_ATTEMPTS = 5`, `LOCK_DURATION = Duration.ofMinutes(15)` | 5 hata eşiği, 15 dakika kilit süresi. |
| `:16-19` | `Caffeine.newBuilder().expireAfterWrite(LOCK_DURATION).maximumSize(10_000).build()` | Bellek içi TTL cache. `maximumSize(10_000)` rastgele kullanıcı adlarıyla bellek doldurma (OOM) saldırısına karşı koruma sağlar. |
| `:21-24` | `isBlocked(String username)` | Sayaç `!= null && >= 5` ise `true`. |
| `:29-35` | `failedAttempts.asMap().merge(username, 1, Integer::sum)` | `ConcurrentMap.merge` atomiktir; eşzamanlı iki hatalı istekte sayaç kaybı olmaz. `count == 5` olunca uyarı loglanır. |
| `:37-39` | `failedAttempts.invalidate(username)` | Başarılı girişte sayacı sıfırlar. |

---

## 4. Akış (`POST /api/auth/refresh` — normal vs replay)

```text
POST /api/auth/refresh { refreshToken: raw }
  │
  ▼
RefreshTokenService.rotate(raw)  [@Transactional(noRollbackFor = BusinessException.class)]
  ├─ 1. hash = SHA-256(raw) → DB'de ara (yoksa 401)
  ├─ 2. revokedAt != null || expired || user.deletedAt != null → 401
  ├─ 3. Atomik UPDATE: markUsed(id, now) WHERE used_at IS NULL AND revoked_at IS NULL
  │       ├─ etkilenen satır == 1 (normal) ──► aynı familyId ile yeni token kaydet → 200 (yeni access + refresh)
  │       └─ etkilenen satır == 0 (REPLAY!) ─► revokeFamily(familyId, now) → log.warn → 401
  │                                            (noRollbackFor sayesinde revokeFamily COMMIT edilir!)
```

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Brute force deposu | Bellek içi Caffeine | **Redis** (`INCR` + `EXPIRE`) | Birden fazla sunucu örneğinde (horizontal scaling) bellek içi sayaç paylaşılmaz. **Bilinçli erteleme [Faz 6 Redis].** |
| Refresh token saklama | PostgreSQL (hash'li + family rotasyonu) | Redis (TTL ile otomatik silme) veya OAuth2/OIDC (Keycloak) | PostgreSQL + family rotasyonu OAuth 2.0 Security Best Current Practice (RFC 9700) ile uyumludur. |
| Refresh token taşıma | JSON gövdesi (`RefreshRequest`) | `HttpOnly; Secure; SameSite` Cookie | Web tarayıcılarında XSS'e karşı `HttpOnly` cookie daha güvenlidir; mobil/genel REST API'lerde JSON gövdesi yaygındır. |
| Rate limiting kapsamı | Yalnızca kullanıcı adı bazlı | Kullanıcı adı + IP bazlı (Bucket4j / API Gateway) | Tek IP'den binlerce farklı kullanıcı adına deneme (password spraying) için IP limiti de eklenir. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **`LoginAttemptService` büyük/küçük harf duyarlılığı (açık bulgu):** `username` olduğu gibi anahtar yapılıyor (`LoginAttemptService.java:22,30`). `"ali"` ve `"Ali"` ayrı sayaç tutar. | **Açık bulgu.** PostgreSQL `username = ?` karşılaştırması büyük/küçük harf duyarlı olduğu için mevcut kodda `"Ali"` zaten giriş yapamaz, ama cache farklı varyasyonlarla doldurulabilir ve ileride case-insensitive giriş açılırsa kilit atlatılabilir. | Anahtarı `username.toLowerCase(Locale.ROOT)` ile normalize etmek önerilir. |
| 2 | **`LoginAttemptService` kilit süresinin her yazmada uzaması (açık bulgu):** `expireAfterWrite(15 dk)` (`:17`) her `merge` çağrısında süreyi sıfırdan başlatır (sliding window). `AuthService.login:72` kilitliyse `isBlocked` ile hemen 429 döndüğü için kilit sonrası normal istekler `recordFailure`'a ulaşmaz; ancak 1.–4. denemelerde pencere sürekli kayar ve eşzamanlı 5.–6. yarışta süre uzayabilir. | **Açık bulgu.** | Sabit kilit süresi isteniyorsa cache değerinde sayaç + `lockedUntil` zamanı tutularak kontrol yapılabilir. |
| 3 | **Brute force sayacı bellek içi (Caffeine)** | **Bilinçli erteleme [Faz 6 Redis].** Risk: uygulama yeniden başlayınca kilitler sıfırlanır; çoklu sunucuda limit N katına çıkar. | Faz 6'da Redis'e taşınacaktır. |
| 4 | **`AuthServiceImpl` arayüzsüz; e-posta küçük harfe çevrilmiyor; şifre değiştirme ucu yok** | **Bilinçli ertelemeler.** | İlgili fazlarda ele alınacaktır. |
| 5 | **Logout mevcut access token'ı iptal etmez** | Standart JWT ödünleşimi (15 dk kısa ömür). | Acil iptal gerekirse access token blacklist veya `tokenVersion` eklenebilir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- **Ölü kod ve fazladan sorgu (`AuthService.java:60-62`):** `register` içinde `loadUserByUsername` ve `String token = jwtService.generateToken(userDetails)` hiç kullanılmıyor; hemen sonraki satırda `buildAuthResponse` zaten yeni token üretiyor. Silinmesi önerilir.
- **Süresi dolmuş refresh token temizliği yok:** `refresh_tokens` tablosunda kullanılmış/iptal/süresi dolmuş satırlar birikir (Modül 02'de de not edildi).
- **Eksik test:** `AuthServiceImpl` (`register`, `login` + `LoginAttemptService` entegrasyonu, `refresh`, `logout`) ve `AuthController` için birim/HTTP testi yok.

---

## 8. İlgili testler

| Test sınıfı | Test sayısı | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|---|
| `RefreshTokenServiceTest` | 11 | Token yok/iptal/süresi dolmuş/silinmiş kullanıcı → 401; bilinmeyen ile iptal edilmişin **aynı mesajı** verdiğini (`:145-159`); `markUsed == 0` replay durumunda `revokeFamily` çağrılıp yeni token kaydedilmediğini (`:162-178`); başarılı rotasyonda aynı `familyId` + SHA-256 hash + 43 karakter ham token (`:181-209`); her login'de yeni aile (`:217-241`); `logout` ve `revokeAllForUser`. | **`@Transactional(noRollbackFor)` davranışını kanıtlamaz!** Mockito birim testi olduğu için gerçek Spring proxy ve DB rollback çalışmaz; `noRollbackFor` silinse bile bu 11 test geçmeye devam eder! |
| `LoginAttemptServiceTest` | 4 (biri 6 satırlı `@CsvSource`) | 0–4 arası bloksuz, 5+ bloklu; başarı sayacı sıfırlar; kullanıcılar birbirinden bağımsızdır. | 15 dakikalık TTL süresinin dolmasını (saat enjekte edilmediği için) ve eşzamanlı thread güvenliğini sınamaz. |

---

## 9. Mülakat soruları

1. **Refresh token rotasyonu ve aile (family) yaklaşımı hangi saldırıyı tespit eder?**
   Çalınmış refresh token'ın tekrar kullanılmasını (replay attack). Kullanılmış bir token yeniden geldiğinde tüm aile iptal edilerek hem saldırganın hem kullanıcının o oturumu kapatılır.
2. **`RefreshTokenService.rotate` üzerindeki `@Transactional(noRollbackFor = BusinessException.class)` kaldırılırsa ne olur?**
   Replay tespit edildiğinde `revokeFamily` çalıştıktan sonra fırlatılan `BusinessException` (`RuntimeException`) transaction'ı rollback eder; aile iptali veritabanına yazılmaz ve saldırganın yeni token'ı geçerli kalır.
3. **Refresh token veritabanında neden BCrypt yerine SHA-256 ile saklanır?**
   BCrypt rastgele tuzlu olduğu için DB'de doğrudan aranmaz (`WHERE token_hash = ?`). 256-bit `SecureRandom` token zaten yüksek entropilidir; deterministik SHA-256 hem güvenli hem indekslenebilirdir.
4. **`markUsed` neden `if (token.getUsedAt() == null)` yerine SQL'de `WHERE used_at IS NULL` ile yapılmaktadır?**
   İki eşzamanlı isteğin yarış durumunda (race condition) ikisinin de Java tarafında `usedAt == null` okuyup iki yeni token üretmesini önlemek için. Koşullu UPDATE veritabanı düzeyinde atomiktir.
5. **Bellek içi (Caffeine) brute force korumasının üretimde sınırları nelerdir?**
   Uygulama yeniden başlayınca sayaçlar sıfırlanır ve yatay ölçeklenmiş (birden fazla instance) sistemde her sunucu kendi sayacını tutar; çözüm Redis gibi ortak bir depodur.

---

## 10. Kendini sına

1. `AuthServiceImpl.login` içinde `loginAttemptService.isBlocked(username)` kontrolü neden `authenticationManager.authenticate(...)` çağrısından **önce** yapılır?
2. Bir kullanıcı telefonundan ve bilgisayarından giriş yaptı. Telefondan `logout` çağırırsa bilgisayardaki oturumu kapanır mı? Neden?
3. `RefreshTokenService.rotate` metodunda `usedAt != null` kontrolü neden `:53-57` `if` bloğunda değil de `:60` `markUsed` sorgusuyla yapılmaktadır?
4. `RefreshTokenServiceTest` içindeki 11 testin tamamı geçiyorken `@Transactional(noRollbackFor = BusinessException.class)` silinse testler bunu yakalar mı? Neden?
5. `AuthServiceImpl.register` içinde `:60-62` satırlarının gereksiz olmasının sebebi nedir?

---

## 11. Alıştırma

**Kağıt-kalem / zihinsel simülasyon (kodu değiştirmeden):**

1. Bir saldırganın kullanıcının refresh token'ı `T1`'i çaldığını varsayın.
2. Saat 10:00'da saldırgan `T1` ile `/api/auth/refresh` çağırır → `T1.used_at` dolar, yeni `T2` (aynı `family_id`) üretilir.
3. Saat 10:05'te gerçek kullanıcı `T1` ile `/api/auth/refresh` çağırır.
4. `RefreshTokenService.rotate` (`:46-68`) satır satır izlendiğinde:
   - `:53-57` `if` bloğuna girer mi?
   - `:60` `markUsed` kaç döner?
   - `:61` `revokeFamily` hangi satırları (`T1` mi, `T2` mi, ikisini birden mi) iptal eder?
   - Saat 10:06'da saldırgan elindeki `T2` ile `/refresh` çağırırsa hangi satırda ve hangi HTTP koduyla reddedilir?

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Refresh token rotasyonu ve aile (family) mantığı çalınmış bir token'ı nasıl tespit edip durdurur ve bu akışta `noRollbackFor` neden kritik bir rol oynar?"*

---

## Cevaplar

1. Kilitli bir hesap için veritabanına gitmeyi ve CPU yoğun BCrypt şifre karşılaştırmasını yapmayı baştan engellemek için (`AuthService.java:72-73`).
2. Hayır, kapanmaz. Her login `createForLogin` ile ayrı bir `familyId` üretir (`RefreshTokenService.java:41`). `logout` yalnızca gönderilen token'ın ailesini iptal eder (`:73`).
3. İki sebebi var: (a) Kullanılmış token geldiğinde yalnızca 401 dönmek yetmez, `revokeFamily` ile tüm aileyi iptal etmek gerekir; (b) `WHERE used_at IS NULL` koşullu UPDATE eşzamanlı iki isteğin yarışını atomik olarak çözer.
4. Hayır, yakalamaz. `RefreshTokenServiceTest` saf Mockito birim testidir; Spring'in `@Transactional` proxy'si ve gerçek veritabanı transaction'ı çalışmaz. Bunu ancak bir entegrasyon testi (`@SpringBootTest` + Testcontainers) kanıtlayabilir.
5. `:60`'ta gereksiz bir `loadUserByUsername` SELECT'i yapılır, `:62`'de üretilen `token` değişkeni hiç kullanılmaz ve `:64`'te `buildAuthResponse` zaten yeni access ve refresh token üretir.
