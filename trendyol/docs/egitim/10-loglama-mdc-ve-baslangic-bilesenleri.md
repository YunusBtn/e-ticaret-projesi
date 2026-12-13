# Modül 10 — Loglama / MDC ve Başlangıç Bileşenleri

**Derinlik:** orta. MDC (Mapped Diagnostic Context) ve `ThreadLocal` yaşam döngüsü, log injection koruması, `userId` temizlenme bulgusu ve `CommandLineRunner` tabanlı başlangıç bileşenleri incelenmiştir.
**Dosyalar:** `config/RequestIdFilter.java`, `config/JwtFilter.java` (`:62`), `application.properties` (`:33`), `config/AdminDataInitializer.java`, `config/TestDataSeeder.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:**
- **MDC ve `RequestIdFilter`:** Yoğun bir acil serviste her hastaya kapıda takılan **bileklik numarasıdır** (`X-Request-Id`). Aynı anda 50 hasta (50 eşzamanlı HTTP isteği) işlem görürken laboratuvar, röntgen ve doktor kayıtları (log satırları) birbirine karışır; bileklik numarası sayesinde tek bir isteğin tüm logları saniyeler içinde filtrelenebilir.
- **`AdminDataInitializer` ve `TestDataSeeder`:** Dükkan sabah açılmadan önce kepenkleri kaldırıp kasayı hazırlayan (`ADMIN` yoksa oluştur) ve prova gününde (`dev` profili) vitrine örnek ürünler dizen (`TestDataSeeder`) **açılış görevlileridir**.

---

## 2. Kavramlar

### 2.1 MDC (Mapped Diagnostic Context) ve `ThreadLocal`
- **MDC**, SLF4J/Logback'in her iş parçacığına (thread) özel tuttuğu bir `Map<String, String>` alanıdır (`ThreadLocal` tabanlıdır).
- Bir isteği işleyen thread'de `MDC.put("requestId", "a1b2c3d4")` dendiğinde, o istek boyunca controller, servis veya exception handler'da yazılan **tüm `log.info/warn/error` satırlarına** otomatik olarak bu değer eklenir (`application.properties:33`: `logging.pattern.level=%5p [%X{requestId:-}] [%X{userId:-}]`).
- **Thread Pool Tehlikesi (Neden `finally` içinde temizlemek şarttır?):** Tomcat her istek için yeni thread açmaz; mevcut thread'leri **havuzdan (thread pool)** yeniden kullanır. İstek bitiminde `MDC.clear()` yapılmazsa, bir sonraki farklı kullanıcının isteği aynı thread'e düştüğünde **önceki isteğin `requestId` ve `userId` bilgisi** yeni loglara sızar!

### 2.2 Correlation ID (`X-Request-Id`) ve Log Injection Koruması
- İstemci veya API Gateway bir `X-Request-Id` başlığı gönderirse sunucu bunu kabul edip hem loglarına hem de HTTP yanıt başlığına (`response.setHeader`) geri yazar. Böylece frontend/gateway loglarıyla backend logları birebir eşleştirilebilir.
- **Log Injection (CRLF) riski:** İstemciden gelen başlık doğrudan loga basılırsa saldırgan `\r\nINFO ...` ekleyerek sahte log satırları üretebilir. `RequestIdFilter.java:24` bunu regex beyaz listesiyle (`^[a-zA-Z0-9]{8,64}$`) engeller.

### 2.3 `CommandLineRunner` ve `@ConditionalOnProperty`
- `CommandLineRunner` uygulayan Spring bean'leri, `ApplicationContext` tamamen açılıp Flyway ve Hibernate doğrulaması bittikten **hemen sonra** `run(String... args)` metodunu çalıştırır.
- `@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")` (`TestDataSeeder.java:29`): ilgili ayar `true` değilse bu bean **hiç oluşturulmaz** (üretimde `app.seed.enabled=false` olduğu için `TestDataSeeder` belleğe bile yüklenmez).

---

## 3. Kod turu

### 3.1 `RequestIdFilter.java` (`:17-53`)

| Satır | Kod | Ne yapıyor, neden böyle |
|---|---|---|
| `:18` | `@Order(Ordered.HIGHEST_PRECEDENCE)` | Filtrenin en başta çalışmasını ister; böylece güvenlik filtrelerinin ürettiği loglar da `requestId` taşır. *(Not: Boot 4'te Security filtresiyle kesin sırası ⚠️ doğrulanmalı.)* |
| `:24` | `SAFE_ID = Pattern.compile("^[a-zA-Z0-9]{8,64}$")` | Log injection ve aşırı uzun başlık saldırılarına karşı beyaz liste. *(Küçük not: tire `-` kabul etmediği için istemciden gelen standart UUID'leri reddedip yeni 8 karakterlik ID üretir.)* |
| `:34-37` | `resolveRequestId(...)` → `MDC.put(MDC_KEY, requestId)` → `response.setHeader(HEADER, requestId)` | Geçerli başlık varsa onu kullanır, yoksa 8 karakterlik UUID parçası üretir (`:51`), MDC'ye ve yanıt başlığına yazar. |
| `:38-43` | `try { filterChain.doFilter(...); } finally { MDC.clear(); }` | İstek başarıyla da bitse, exception da fırlatsa `finally` bloğu **kesinlikle çalışır** ve o thread'deki tüm MDC anahtarlarını (`requestId` + `userId`) temizler. |

### 3.2 `JwtFilter.java:62` ve `application.properties:33`
- `JwtFilter.java:62`: Doğrulanmış kullanıcı `UserPrincipal` ise `MDC.put("userId", String.valueOf(principal.getId()));` ekler.
- `application.properties:33`: `logging.pattern.level=%5p [%X{requestId:-}] [%X{userId:-}]` → Log çıktısı örneği: `INFO [a1b2c3d4] [42] ...` (anonim istekte `userId` boş kalır: `[a1b2c3d4] []`).

### 3.3 `AdminDataInitializer.java` (`:14-52`)
- `:36-39` `if (userRepository.existsByRole(Role.ADMIN))` → sistemde zaten en az bir yönetici varsa (idempotent kontrol) hiçbir şey yapmadan çıkar.
- `:41-48` Yönetici yoksa `app.admin.*` özelliklerinden ilk yöneticiyi oluşturur, e-postayı `EmailNormalizer.normalize` ile küçük harfe çevirir (`:43`), şifreyi `passwordEncoder.encode` ile BCrypt'ler (`:44`) ve kaydeder.

### 3.4 `TestDataSeeder.java` (`:26-181`)
- `:29` `@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")` — yalnızca `dev` profilinde aktif (`application-dev.properties:1`).
- `:61-66` `@Transactional` + `if (userRepository.count() > 10) return;` — veritabanında zaten veri varsa tekrar üretmez.
- `:68-70` 50 kullanıcı (`Test1234!` tek kez BCrypt'lenip paylaşılır — açılışı hızlandırmak için `:83`), 40 ürün ve 200 rastgele sipariş üretir.
- `:79` `log.info("Seed kullanıcılarının hepsinin şifresi: Test1234!");` — **bilinçli erteleme** (yalnızca `dev` profilinde çalışır).

---

## 4. Akış (MDC yaşam döngüsü)

```text
HTTP İsteği (Tomcat Thread #7)
  ├─ [1] RequestIdFilter: MDC.put("requestId", "9f3a1c2b")  +  Response Header: X-Request-Id
  ├─ [2] JwtFilter: token geçerli → MDC.put("userId", "42")
  ├─ [3] Controller / Service / GlobalExceptionHandler:
  │        tüm loglar otomatik:  WARN [9f3a1c2b] [42] ...
  └─ [4] RequestIdFilter finally: MDC.clear()  ──► Thread #7 temiz olarak havuza döner
```

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| İstek izleme | Özel `RequestIdFilter` + MDC | **Micrometer Tracing** + OpenTelemetry (`traceId`, `spanId`) | Mikroservis mimarisinde servisler arası dağıtık izleme (distributed tracing) için OpenTelemetry standarttır; tek servisli API'de `RequestIdFilter` + MDC sade ve etkilidir. |
| Log biçimi | Düz metin (Logback varsayılanı) | Yapılandırılmış JSON log (`logstash-logback-encoder`) | ELK / Loki / Datadog gibi merkezi log toplayıcılarına JSON log basmak sektörde yaygındır (Faz 9 Observability). |
| İlk yönetici kurulumu | `CommandLineRunner` (`AdminDataInitializer`) | Flyway repeatable/Java migration veya CLI bootstrap komutu | `CommandLineRunner` Spring Boot projelerinde en pratik ve yaygın yoldur. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **MDC'deki `userId` temizleniyor mu? (Açık bulgu)** | **Normal akışta evet, ama dış filtreye bağımlı.** `JwtFilter.java:62` `MDC.put("userId", ...)` yapar ama kendisi silmez; temizliği `RequestIdFilter.java:42` `finally { MDC.clear(); }` yapar. `RequestIdFilter`'ın çalışmadığı bir bağlamda (ör. filtre sırası değişirse veya belirli dilim testlerinde) `userId` thread'de kalabilir. | `JwtFilter` kendi `try-finally` bloğunda `MDC.remove("userId")` çağırarak savunmayı kendi içinde garantiye almalıdır. |
| 2 | **`TestDataSeeder` seed şifresini logluyor (`:79`)** | **Bilinçli erteleme.** Yalnızca `dev` profilinde çalışır. | `dev` profilinin üretimde asla açılmadığından emin olunmalıdır. |
| 3 | **`AdminDataInitializer` çoklu instance yarışı** | Aynı anda iki uygulama örneği boş DB ile başlatılırsa ikisi de `existsByRole == false` görüp aynı `adminUsername` ile `save` dener; ikincisi `UNIQUE` ihlaliyle açılışta çöker. | Tek instance'da sorun yok; çoklu instance'da `DataIntegrityViolationException` yakalanıp yok sayılabilir veya DB kilidi kullanılabilir. |
| 4 | **`RequestIdFilter` 8 karakterlik UUID parçası (`:51`)** | 32 bit rastgelelik; çok yüksek trafikte gün içinde çakışma ihtimali vardır. | Tam UUID (36 karakter) veya en az 16 karakter + `SAFE_ID` regex'ine `-` tire eklenmesi önerilir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- **Kullanılmayan değişken (`TestDataSeeder.java:141-143`):** `seedOrders` içinde rastgele geçmiş tarihli `LocalDateTime createdAt` hesaplanıyor ama `order` nesnesine hiç atanmıyor (zaten atansa da `@PrePersist` auditing üzerine yazardı). Ölü kod olarak silinebilir.
- **`TestDataSeeder.java:92`:** `(first + last).toLowerCase()` yerine `Locale.ROOT` kullanmak daha tutarlıdır (listede büyük `I` yok ama iyi alışkanlık).
- **Eksik test:** `RequestIdFilter` için birim/MockMvc testi (geçerli `X-Request-Id` korunuyor mu, zararlı karakterli başlık reddedilip yeni ID üretiliyor mu, istek sonunda MDC temizleniyor mu) henüz yoktur.

---

## 8. İlgili testler

| Test | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|
| `DatabaseMigrationTest.adminOlusturuldu` (`:51-58`) | `AdminDataInitializer`'ın `application-test.properties` değerleriyle `test-admin` yöneticisini `Role.ADMIN` ve `deletedAt = null` olarak oluşturduğunu kanıtlar. | `AdminDataInitializer`'ın ikinci çalışmada (admin varken) atladığını; `TestDataSeeder`'ı; `RequestIdFilter` ve MDC temizliğini sınamaz. |

---

## 9. Mülakat soruları

1. **MDC nedir ve Tomcat gibi thread pool kullanan sunucularda `MDC.clear()` neden `finally` bloğunda çağrılır?**
   MDC, loglara istek bağlamı (`requestId`, `userId`) ekleyen `ThreadLocal` tabanlı bir haritadır. Thread'ler havuzda yeniden kullanıldığı için `finally` ile temizlenmezse bir isteğin bilgisi sonraki isteğin loglarına sızar.
2. **İstemciden gelen `X-Request-Id` başlığı neden doğrudan loga yazılmadan önce regex ile doğrulanır?**
   Log Injection (CRLF) saldırısını ve aşırı büyük başlıklarla log şişirmeyi engellemek için.
3. **`@ConditionalOnProperty` ne işe yarar?**
   Bir Spring bean'inin yalnızca belirli bir yapılandırma özelliği istenen değere sahipse oluşturulmasını sağlar (`TestDataSeeder` yalnızca `app.seed.enabled=true` iken yüklenir).
4. **`TestDataSeeder.seedUsers` içinde `passwordEncoder.encode("Test1234!")` neden döngünün dışında tek kez çağrılmıştır?**
   `BCryptPasswordEncoder(12)` kasıtlı olarak yavaştır; 50 kullanıcı için 50 kez hash'lemek uygulama açılışını saniyelerce uzatırdı. Test verisi olduğu için tek hash paylaşılır.
5. **Async (`@Async`) bir metoda geçildiğinde MDC değerleri otomatik taşınır mı?**
   Hayır. MDC `ThreadLocal` kullandığı için farklı bir thread'e geçildiğinde kaybolur; taşınması için `TaskDecorator` gerekir.

---

## 10. Kendini sına

1. `RequestIdFilter.java:42`'deki `MDC.clear()` satırı silinirse canlı ortamda loglarda nasıl bir hata görülür?
2. İstemci `X-Request-Id: 550e8400-e29b-41d4-a716-446655440000` (standart tireli UUID) gönderirse `RequestIdFilter` bu değeri kabul eder mi? Neden?
3. `JwtFilter.java:62`'nin MDC'ye koyduğu `userId` şu an hangi sınıf tarafından temizlenmektedir? Bunun riski nedir?
4. Uygulama `dev` profili kapalıyken (üretim varsayılanı) başlatıldığında `TestDataSeeder` çalışır mı?
5. `AdminDataInitializer` uygulama her yeniden başlatıldığında yeni bir admin oluşturmayı nasıl engeller?

---

## 11. Alıştırma

**Kağıt-kalem / kısa deney:**
`curl` veya Postman ile `GET /api/products/getAll` ucuna iki farklı istek gönderin:
1. `X-Request-Id: test12345678` başlığıyla → yanıt başlığında aynı değerin döndüğünü ve konsol logunda `[test12345678]` yazdığını gözlemleyin.
2. `X-Request-Id: kotu-id-veya-kisa` başlığıyla → yanıt başlığında bunun reddedilip 8 karakterlik yeni bir ID üretildiğini doğrulayın.

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"MDC ve `X-Request-Id` bir üretim hatasını ayıklarken nasıl yardımcı olur, neden `finally` bloğunda temizlenmelidir ve `AdminDataInitializer` ile `TestDataSeeder` uygulamanın açılışında nasıl devreye girer?"*

---

## Cevaplar

1. Thread havuzundan yeniden kullanılan iş parçacıkları önceki isteğin `requestId` ve `userId` bilgisini taşır; farklı kullanıcıların logları yanlış ID'lerle karışır.
2. Hayır, reddeder ve yeni 8 karakterlik ID üretir (`RequestIdFilter.java:24,48-51`). Çünkü `SAFE_ID` regex'i `^[a-zA-Z0-9]{8,64}$` yalnızca harf ve rakam kabul eder, tire (`-`) içermez.
3. `RequestIdFilter.java:42` (`MDC.clear()`) tarafından temizlenir. Riski: `JwtFilter` kendi temizliğini yapmadığı için dış filtreye bağımlıdır; `RequestIdFilter` devre dışı kalırsa `userId` sızar.
4. Hayır, bean hiç oluşturulmaz (`@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")`, `TestDataSeeder.java:29`; temel dosyada `false`).
5. `if (userRepository.existsByRole(Role.ADMIN)) return;` kontrolüyle (`AdminDataInitializer.java:36-39`).
