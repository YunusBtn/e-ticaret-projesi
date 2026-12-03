# Modül 01 — Yapılandırma ve Profiller

**Derinlik:** basit modül → "ne işe yarar / neden var / dikkat noktası" seviyesi. Söz dizimi ezberlemene gerek yok.
**Dosyalar:** `pom.xml`, `src/main/resources/application.properties`, `application-dev.properties`, `src/test/resources/application-test.properties`, `.env.example`, `TrendyolApplication.java`
**Not:** `.env` açılmadı. `.env.example`'a dokunulmadı; içindeki `JWT_SECRET` değerini sen düzelteceğin için burada **hiç alıntılamıyorum**.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Uygulama bir restoran mutfağı olsun.
- `pom.xml` = **malzeme ve ekipman listesi** (hangi kütüphaneler lazım).
- `application.properties` = **mutfağın ayar panosu** (ocak kaç derece, hangi depoya bağlanacağız).
- Profiller (`dev`, `test`) = **"prova modu" ve "servis modu"**: prova modunda deneme yemeği (test verisi) pişer, servis modunda pişmez.
- Ortam değişkenleri (`DB_PASSWORD` vb.) = **kasanın anahtarı**: panoya yazılmaz, kasadan alınır.

Bu modül, uygulamanın **ayağa kalkmadan önce** ihtiyaç duyduğu her şeyi anlatır. Buradaki hata genelde "uygulama hiç açılmıyor" şeklinde görünür.

---

## 2. Kavramlar (mini dersler)

### 2.1 Maven, `pom.xml` ve "starter"
- **Ne:** Maven, bağımlılıkları (kütüphaneleri) indiren ve projeyi derleyen araçtır. `pom.xml` onun tarif defteridir.
- **Starter:** Bir işi yapmak için gereken kütüphane demetidir. Örn. `spring-boot-starter-data-jpa` tek satırla JPA + Hibernate + bağlantı havuzunu getirir.
- **Olmasaydı:** Her kütüphaneyi ve uyumlu sürümünü elle bulup yazmak zorunda kalırdın; sürüm uyumsuzluğu (jar cehennemi) çıkardı.

### 2.2 Parent POM ve sürüm yönetimi (BOM)
- `spring-boot-starter-parent` 4.1.1 (`pom.xml:5-10`) yüzlerce kütüphanenin **birbiriyle uyumlu sürümlerini** önceden belirler. Bu yüzden çoğu bağımlılıkta `<version>` yazılmaz.
- **Dikkat:** Sürüm yazılan bağımlılıklar Boot'un listesinde olmayanlardır: MapStruct (`:58`), springdoc 3.0.1 (`:98`), jjwt 0.12.6 (`:105-116`). Bunların Boot 4.1.1 ile uyumunu **sen** takip edersin. springdoc 3.0.1'in Boot 4 ile uyumu için ⚠️ doğrulanmalı (uygulama bu haliyle çalışıyorsa pratikte uyumlu demektir, ama resmi uyumluluk tablosuna bakmadım).

### 2.3 Scope (kapsam)
| Scope | Anlamı | Projedeki örnek |
|---|---|---|
| (yok / compile) | Derleme + çalışma | `spring-boot-starter-security` |
| `runtime` | Derlerken gerekmez, çalışırken gerekir | `postgresql` (`:64`), `jjwt-impl` (`:111`) |
| `test` | Yalnızca testlerde | `spring-boot-starter-test` (`:125`) |
| `optional` | Başkasına geçmez | `lombok` (`:69`) |

`jjwt-api` derleme anında kodun gördüğü arayüzdür, `jjwt-impl` ve `jjwt-jackson` gerçek işi yapan gizli motordur; bu yüzden `runtime`.

### 2.4 Annotation processor (derleme zamanı kod üreticisi)
- **Lombok** getter/setter/constructor üretir, **MapStruct** mapper sınıflarını üretir. İkisi de derleme sırasında çalışır (`pom.xml:171-191`).
- **Neden `lombok-mapstruct-binding` var** (`:186-190`, yorum `:182-185`): ikisi aynı anda çalışırsa MapStruct, Lombok'un ürettiği getter'ları henüz göremeyebilir. Köprü sıralamayı garanti eder.
- **Bozulursa:** Mapper'lar boş/`null` alanlar döndürür veya derleme hata verir. Hata mesajı kodunla değil, build ayarınla ilgili olur; bu yüzden "kodda hata yok ama alanlar null" görürsen buraya bak.
- Test derlemesi için aynı üçlü ayrıca tekrarlanmış (`:201-219`). Gerekli, çünkü derleme ve test-derleme ayrı çalışır.

### 2.5 Property (ayar) ve `${...}` yer tutucu
- `application.properties` satırları `anahtar=değer`dir. `${DB_USERNAME}` demek "bu değeri **ortam değişkeninden** (veya başka bir ayar kaynağından) al" demektir.
- `${JWT_REFRESH_EXPIRATION:604800000}` (`:30`) → iki nokta üst üste sonrası **varsayılan değerdir**: değişken yoksa 7 gün (604 800 000 ms).
- **Varsayılansız yer tutucu** eksikse uygulama **açılışta** `Could not resolve placeholder` ile çöker. Bu iyi bir şeydir ("fail fast"): yanlış yapılandırmayla sessizce çalışmaktan iyidir.

### 2.6 Ayarların öncelik sırası (kabaca)
Yüksek → düşük (Spring Boot dokümanındaki sıranın basitleştirilmiş hali):
1. Komut satırı argümanları
2. **Ortam değişkenleri**
3. `application-{profil}.properties` (örn. `-dev`)
4. `application.properties`

Bu yüzden `SPRING_DATASOURCE_URL` ortam değişkeni, `application.properties:3`'teki `localhost` adresinin üstüne yazar. **Docker'da tam olarak bunu yapıyoruz** (`compose.yaml:33`). Ortam değişkenindeki `SPRING_DATASOURCE_URL`'in `spring.datasource.url`'e dönüşmesine "relaxed binding" denir.

### 2.7 Profil (profile)
- Aynı kodu farklı ortamlarda farklı ayarlarla çalıştırma yolu. `SPRING_PROFILES_ACTIVE=dev` dersen `application-dev.properties` da yüklenir ve çakışan anahtarları ezer.
- `dev` profilinin yaptığı (`application-dev.properties:1-5`): test verisi üretimini açar (`app.seed.enabled=true`), SQL'i konsola basar (`show-sql`, `format_sql`), Swagger'ı açar.
- Temel dosyada bunların hepsi **kapalı** (`application.properties:13,24,25`). Yani "güvenli varsayılan": hiçbir şey belirtmezsen üretim gibi davranır.

### 2.8 Sır (secret) yönetimi
- Şifre, JWT anahtarı gibi değerler **kod deposuna girmemeli**. Burada yaklaşım: değerler ortam değişkeninden gelir; `.env` yerelde tutulur ve git'e girmez (`.gitignore:36-39`: `.env` ve `.env.*` yasak, `!.env.example` istisna).
- `.env.example` = hangi değişkenlerin gerektiğini gösteren **sahte değerli şablon**. Gerçek sır içermemelidir.
- Spring Boot `.env` dosyasını **kendiliğinden okumaz**. `compose.yaml` onu okur ve konteynere ortam değişkeni olarak verir. Yerel (IDE'den) çalıştırmada değişkenlerin nasıl verildiğini dosyalardan göremiyorum (IDE çalıştırma ayarı olabilir); bunu sen biliyorsun.

### 2.9 `jwt.secret` neden Base64?
`JwtService.java:67` değeri `Decoders.BASE64.decode(secretKey)` ile çözüyor; yani env'deki değer **Base64 biçiminde** olmalı. HS256 için anahtar yeterince uzun olmalı (en az 256 bit); kısaysa jjwt anahtarı reddeder (`WeakKeyException`) ⚠️ doğrulanmalı (jjwt 0.12.6 davranışı; ayrıntı Modül 05'te).

---

## 3. Kod turu

### 3.1 `pom.xml` — önemli noktalar

| Satır | Ne yapıyor | Neden / Olmasaydı |
|---|---|---|
| `:5-10` | Parent: Boot 4.1.1 | Sürüm uyumu tek yerden yönetilir. |
| `:30` | `java.version` = 21 | Derleyici Java 21 hedefler. Başka JDK ile derlersen uyarı/hata. |
| `:32,34,36` | MapStruct, binding, jjwt sürümleri `properties` içinde | Sürüm tek yerde değişir. |
| `:41-43` | `starter-data-jpa` | JPA/Hibernate + Spring Data. |
| `:45-47` | `starter-security` | Güvenlik filtre zinciri. |
| `:48-52` | `starter-webmvc` | Boot 4'te MVC'nin asıl starter'ı (yorum `:48`: eski adı `starter-web`). |
| `:72-75` | `starter-validation` | `@Valid`, `@NotBlank` vb. (Modül 04). |
| `:79-82` | `caffeine` | Bellek içi cache; brute force sayacı için (Modül 06). |
| `:85-93` | `starter-flyway` + `flyway-database-postgresql` | Yorum `:83-84`: Boot 4'te yalnız `flyway-core` yetmiyor, starter lazım. Postgres modülü olmadan Flyway PG'yi tanımaz. |
| `:95-99` | springdoc | Swagger arayüzü. |
| `:122-150` | test bağımlılıkları | JUnit/Mockito/AssertJ, MockMvc (`webmvc-test`, Boot 4'te ayrı starter), security-test, Testcontainers. |
| `:154-224` | build: Boot plugin + compiler plugin (annotation processor yolları) | Bkz. 2.4. |

### 3.2 `application.properties`

| Satır | Anahtar | Ne işe yarar | Bozulursa |
|---|---|---|---|
| `:3` | `spring.datasource.url` | DB adresi: `localhost:5432`, veritabanı `trendyol`, **şema** `trendyol` (`currentSchema`) | Yanlışsa uygulama DB'ye bağlanamaz. Docker'da env ile ezilir. |
| `:4-5` | kullanıcı/şifre | Ortamdan gelir (`${...}`), repoda yok | Env eksikse açılışta çöker. |
| `:7-8` | `jwt.expiration`, `jwt.secret` | Access token süresi (ms) ve imza anahtarı | `jwt.secret` değişirse **eski tüm access token'lar geçersiz** olur (imza tutmaz). |
| `:10-12` | `app.admin.*` | İlk yöneticiyi oluşturmak için (Modül 10) | Eksikse açılışta çöker. |
| `:13` | `app.seed.enabled=false` | Test verisi varsayılan **kapalı** | `true` olursa 50 kullanıcı/40 ürün/200 sipariş üretilir (Modül 10). |
| `:15` | `ddl-auto=validate` | Hibernate şemayı **yaratmaz**, yalnızca entity'lerle uyumu **doğrular** | `update/create` olsaydı Hibernate şemayı kendi kafasına göre değiştirirdi; Flyway ile çakışırdı. `validate` uyumsuzlukta açılışı durdurur (güvenli). |
| `:16` | `hibernate.default_schema` | Tüm SQL'lerde `trendyol.` şeması | Eksikse tablolar `public`'te aranır → "tablo yok". |
| `:18` | `flyway.schemas` | Flyway'in çalışacağı şema | Modül 02. |
| `:20-21` | sayfalama varsayılan 10, en çok 50 | İstemci `size=100000` isteyemez (DoS önlemi) | Modül 09. |
| `:22` | `default_batch_fetch_size=20` | N+1 sorgu problemini hafifletir: lazy ilişkiler 20'şer toplu çekilir | Modül 03. |
| `:24-25` | Swagger kapalı | Üretimde API dokümanı sızmasın | `dev` profili açar. |
| `:27` | `open-in-view=false` | Transaction dışında lazy yüklemeyi kapatır (Modül 03/09) | `true` olsaydı DB bağlantısı HTTP isteği boyunca açık kalırdı; kasıtlı olarak kapalı, **iyi uygulama**. |
| `:30` | `jwt.refresh-expiration` | Refresh token süresi, varsayılan 7 gün | — |
| `:33` | `logging.pattern.level` | Her log satırına `[requestId] [userId]` ekler (MDC) | Modül 10. |

### 3.3 `application-dev.properties` (`:1-5`)
Yalnızca **farkları** içerir: seed açık, SQL görünür, Swagger açık. Profil dosyaları temel dosyayı tamamlar, kopyası değildir.

### 3.4 `application-test.properties` (test kaynağı)
- `:1-9` env değişkeni adlarıyla (örn. `JWT_SECRET=`) değer verir. Böylece `application.properties`'teki `${JWT_SECRET}` yer tutucuları **testte env olmadan** çözülür.
- `:2` `DB_USERNAME=kullanilmiyor`: DB bilgisini Testcontainers verir (Modül 11), bu değerler sadece yer tutucu doldurur.
- `:4` test için sabit bir JWT anahtarı. **Bu bir üretim sırrı değil**, yalnızca test amaçlı; repoda bulunması sorun değil. `:8` e-posta `.invalid` uzantılı: gerçek bir adres olmasın diye bilerek.
- `:11` seed kapalı, `:13` SQL log kapalı.
- `JWT_REFRESH_EXPIRATION` yok → varsayılan 7 gün devreye girer (`application.properties:30`).

### 3.5 `TrendyolApplication.java`
- `:8` `@SpringBootApplication`: üç şeyi birden açar → `@Configuration` (bu sınıf yapılandırma kaynağı), **auto-configuration** (classpath'e bakıp otomatik kurulum: JPA bulundu → DataSource kur), **component scan** (`com.yunus` altındaki `@Component/@Service/@RestController` vb. sınıfları bul).
- `:14` `SpringApplication.run`: Spring konteynerini (ApplicationContext) başlatır, gömülü Tomcat'i açar.
- `:9` `@EntityScan("com.yunus.entity")` ve `:10` `@EnableJpaRepositories("com.yunus.repository")`: entity ve repository paketlerini **açıkça** belirtir. `@SpringBootApplication` sınıfı `com.yunus` kökünde olduğu için bunlar zaten varsayılan olarak bulunurdu → **fazlalık ama zararsız** (hangi paketin tarandığını görünür kılar). Not: Boot 4'te `EntityScan` import'u `org.springframework.boot.persistence.autoconfigure` paketinde (`:5`); paketin Boot 4'te taşındığını kod derlendiğine göre doğru kabul ediyorum, taşınma gerekçesini ⚠️ doğrulanmalı.

---

## 4. Akış (uygulama açılırken ayarlar nasıl birleşir)

```text
SPRING_PROFILES_ACTIVE=dev  (.env → compose.yaml:32 → konteyner ortam değişkeni)
        │
        ▼
SpringApplication.run  (TrendyolApplication.java:14)
        │  ayar kaynaklarını topla (öncelik: env > application-dev > application)
        ▼
${DB_USERNAME}, ${JWT_SECRET}... yer tutucularını çöz   ── eksik varsa → açılışta ÇÖKER
        │
        ▼
Flyway migration (V1..V5)  →  Hibernate ddl-auto=validate  →  Bean'ler  →  CommandLineRunner'lar (admin, seed)  →  Tomcat 8080
```
(Flyway'in Hibernate'ten önce çalışması Boot'un varsayılan davranışıdır ⚠️ doğrulanmalı; Modül 02'de ele alacağız.)

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Ayar dosyası biçimi | `.properties` | `application.yml` (hiyerarşik, okunaklı) | İkisi de yaygın; yml daha çok tercih edilir. Teknik fark yok. |
| Sır yönetimi | `.env` + env değişkeni | Vault, AWS/GCP Secret Manager, Kubernetes Secrets | Sektörde üretimde bir sır yöneticisi kullanılır; `.env` yerel geliştirme içindir. Öğrenci projesi için yeterli. |
| Tip güvenli ayar | `@Value("${...}")` (örn. `JwtService.java:18-22`) | `@ConfigurationProperties` ile bir sınıfa bağlama | Çok ayar varsa `@ConfigurationProperties` daha derli toplu, doğrulanabilir. ⚠️ Projeyi bozmaz; öneri. |
| Profil sayısı | `dev`, `test` | `prod` profili de eklenir | Burada `prod` dosyası yok; temel dosya "güvenli varsayılan" görevi görüyor. Bu bir tercih; yaygın olan `application-prod.properties` ile açıkça yazmaktır. |
| Sürüm yönetimi | Parent POM | Kendi BOM'u / `dependencyManagement` | Parent kullanımı en yaygın yoldur. |

---

## 6. Güvenlik ve riskler

| # | Gözlem | Durum | Öneri |
|---|---|---|---|
| 1 | `compose.yaml:32` profil varsayılanı `${SPRING_PROFILES_ACTIVE:-dev}`. `.env.example:1` de `dev`. Yani Docker'da bilerek bir şey belirtmezsen **dev** açılır: seed verisi + Swagger + SQL logu (+ seed şifresinin loga yazılması, bilinçli ertelenen madde). | Bilinçli olduğunu varsayıyorum (yerel geliştirme amaçlı), ama **gerçek ortama taşınırsa tehlikeli**. | Dağıtımda profili açıkça `prod`/boş ver; `dev` varsayılanını yalnızca yerelde kullan. |
| 2 | `.env.example` içindeki `JWT_SECRET` değerini sen düzelteceksin. | Sende. | Düzelttikten sonra yeni bir değer üret; eski değer bir kez bile gerçekte kullanıldıysa **onu döndür (rotate)**, çünkü git geçmişinde kalır. (Format notu: satırda `=` çevresinde boşluk vardı; bunu da düzeltirken gözden geçirmeni öneririm. Dosyaya ben dokunmadım.) |
| 3 | `application.properties:7` `jwt.expiration` varsayılansız; `:30` `jwt.refresh-expiration` varsayılanlı. Tutarsız. | Kasıtlı mı bilmiyorum. | Süreler için ikisine de aynı politika (varsayılanlı veya ikisi de zorunlu) uygula. Çalışmayı bozmaz. |
| 4 | `app.admin.password` ortam değişkeninden geliyor (`:12`). İyi. Ama `AdminDataInitializer` bunu yalnızca ilk kurulumda kullanıyor (Modül 10); sonra env'de kalmaya devam eder. | Bilgi. | Kurulumdan sonra şifreyi değiştirmek ve env'deki başlangıç şifresine güvenmemek iyi pratiktir. |
| 5 | `application.properties:3` DB adresi sabit `localhost`. | Docker'da env ile ezildiği için sorun değil. | — |

**Bilinçli ertelemelerinle ilgili:** bu modülde senin listendeki bir erteleme yok; yukarıdaki maddeler öneridir.

---

## 7. Fazlalıklar / eksikler (öneri)

- `pom.xml:16-28` boş `url/licenses/developers/scm` etiketleri; Initializr şablonundan kalma, zararsız.
- `pom.xml:120` yorumdaki "(Madde 6)" ifadesi eski bir çalışma notundan kalmış; yorum güncel değil.
- `TrendyolApplication.java:9-10` açık `@EntityScan/@EnableJpaRepositories` varsayılanla aynı sonucu veriyor (bkz. 3.5).
- `application.properties:35-40` dosya sonunda boş satırlar.
- `springdoc.api-docs.enabled=false` ve `swagger-ui.enabled=false` iki ayrı bayrak; ikisi de profil ile birlikte açılıp kapanıyor, tutarlı.
- Eksik: `prod` profili ve ayarların doğrulanması (örn. JWT anahtarı çok kısaysa açılışta anlaşılır bir hata). Şu an anahtar hatası ancak ilk token üretiminde ortaya çıkar ⚠️ doğrulanmalı (jjwt anahtarı ne zaman doğruluyor, `getSignInKey()` çağrısıyla — `JwtService.java:66-69`).

---

## 8. İlgili testler

| Test | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|
| `TrendyolApplicationTests.contextLoads` (`TrendyolApplicationTests.java:6-10`) | Uygulama bağlamı açılıyor (bean'ler bağlanıyor) — **ama** | `@SpringBootTest` var, `@ActiveProfiles("test")` ve Testcontainers **yok**. Yani gerçek bir PostgreSQL ve ortam değişkenleri olmadan çalışmaz; ortamında bunlar yoksa bu test kırılır. Çalıştırıp doğrulamadım (build/test komutu çalıştırmak yasak). |
| `DatabaseMigrationTest` (`@ActiveProfiles("test")`, `AbstractIntegrationTest.java:8`) | `application-test.properties` ile bağlam açılıyor; Flyway, PG 18 (Modül 02, 11) | Üretimdeki `.env` değerlerini sınamaz. |
| `OrderControllerJwtTest` (`@TestPropertySource`, `:23` civarı) | Test sınıfına özel `jwt.secret`/`jwt.expiration` veriliyor | Yalnızca o sınıfın bağlamı için geçerli. |

**Çıkarım:** Yapılandırmanın doğruluğu ağırlıklı olarak "uygulama açılıyor mu" ile sınanır. Hangi profilin ve hangi değişkenlerin zorunlu olduğunu otomatik denetleyen özel bir test yok.

---

## 9. Mülakat soruları

1. **`@SpringBootApplication` ne yapar?**
   `@Configuration` + `@EnableAutoConfiguration` + `@ComponentScan` birleşimidir. Sınıfın bulunduğu paket ve altı taranır, classpath'e göre otomatik kurulum yapılır.
2. **Spring Boot'ta property önceliği nasıldır, ortam değişkeni `application.properties`'i ezer mi?**
   Evet. Komut satırı > ortam değişkenleri > profil dosyası > temel dosya (basitleştirilmiş). Docker'da bu yüzden env ile DB adresi verilir.
3. **`ddl-auto=validate` ile `update` farkı nedir, üretimde hangisi?**
   `validate` yalnızca doğrular; `update` şemayı değiştirir. Üretimde şema aracı (Flyway/Liquibase) + `validate` kullanılır.
4. **Profil nedir, neden kullanılır?**
   Ortama özel ayar setidir (dev/test/prod). Aynı kod farklı ortamlarda farklı davranır.
5. **Sırlar neden koda yazılmaz, nasıl yönetilir?**
   Git geçmişinde kalıcıdır, sızarsa geri alınamaz. Ortam değişkeni, secret manager (Vault vb.) kullanılır; repoda yalnızca sahte değerli örnek dosya bulunur.

---

## 10. Kendini sına

1. `JWT_EXPIRATION` ortam değişkenini hiç tanımlamazsan uygulama ne yapar? `JWT_REFRESH_EXPIRATION` için durum nedir?
2. `application.properties:3`'te `localhost` yazıyor ama Docker'da uygulama `db` adlı konteynere bağlanıyor. Bu nasıl oluyor?
3. `app.seed.enabled` temel dosyada `false`, `dev` dosyasında `true`. `dev` profili aktifken hangi değer geçerli olur, neden?
4. `lombok-mapstruct-binding` satırını silersen hangi belirti ile karşılaşırsın?
5. `.env.example` ile `.env` arasındaki fark nedir, hangisi git'e girer?

---

## 11. Alıştırma

**Tahmin et, sonra dene (kodu değiştirme senin işin; deneyden sonra GERİ AL):**

1. `src/main/resources/application.properties` dosyasını **yedekle** (kopyala).
2. `:15` satırındaki `validate`'i `none` yap, uygulamayı aç. Sonra bir entity'ye var olmayan bir kolon eklemeyi hayal et (gerçekten ekleme): `validate` açıkken ne olurdu, `none` ile ne olur? **Önce yazılı tahmin et.**
3. Sonra `:7`'deki `${JWT_EXPIRATION}` yer tutucusunu `${JWT_EXPIRATION:900000}` yap, env'den `JWT_EXPIRATION`'ı kaldırıp aç. Uygulama açıldı mı? Fark nedir?
4. İki değişikliği de **geri al**.

Beklenen öğrenme: "açılışta çökme" ile "sessizce yanlış çalışma" arasındaki farkı hissetmek.

---

## 12. Kendi cümlelerinle

Lütfen **4–5 cümleyle** şunu anlat: *"Bu uygulama ayağa kalkarken ayarlar nereden geliyor, profil ne işe yarıyor ve gizli değerler neden kodun içinde değil?"* Cevabını yaz; eksik/yanlış yerleri nazikçe düzelteceğim. Sen cevaplamadan Modül 02'ye geçmeyeceğim.

---

## Cevaplar

1. `application.properties:7` varsayılansız `${JWT_EXPIRATION}` kullanıyor → değişken yoksa uygulama **açılışta** `Could not resolve placeholder 'JWT_EXPIRATION'` benzeri bir hatayla çöker. `JWT_REFRESH_EXPIRATION` ise varsayılanlı (`:30`) → yoksa 604 800 000 ms (7 gün) kullanılır, çökmez.
2. `compose.yaml:33`'te `SPRING_DATASOURCE_URL` ortam değişkeni veriliyor. Ortam değişkenleri `application.properties`'ten önceliklidir ve relaxed binding ile `spring.datasource.url`'e dönüşür; `localhost` değeri ezilir.
3. `dev` aktifken `true` geçerlidir: profil dosyası temel dosyadan önceliklidir ve aynı anahtarı ezer.
4. Mapper'lar Lombok'un ürettiği getter/setter'ları göremeyebilir; derleme hatası ya da alanları `null` olan response'lar görürsün (belirti derleme/ortama göre değişebilir ⚠️ doğrulanmalı; yorum `pom.xml:182-185` bunu söylüyor).
5. `.env.example` yalnızca sahte değerli şablondur, git'e girer (`.gitignore:39` `!.env.example`). `.env` gerçek sırları taşır ve git'e girmez (`.gitignore:37-38`).
