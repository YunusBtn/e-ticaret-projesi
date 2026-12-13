# Modül 11 — Test Stratejisi (Kısa Özet)

**Derinlik:** kısa özet. Her test sınıfının ayrıntısı ilgili modülde incelenmiştir; bu modül yalnızca genel test piramidini, test türleri arasındaki farkı ve projenin güncel test kapsamını özetler.
**Dosyalar:** `src/test/java/com/yunus/**` (birim testleri, `@WebMvcTest` dilim testleri, Testcontainers entegrasyon testleri `support/*` ve `integration/GercekVeritabaniTest.java`, öğrenme egzersizleri `learning/*`).

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Bir uçağı test ederken her vida için uçağı havalandırmazsınız:
- **Birim testi (Unit Test):** Tek bir motor parçasını masada, diğer parçaları taklit ederek (mock) milisaniyeler içinde denemek.
- **Dilim testi (Slice Test — `@WebMvcTest`):** Yalnızca kokpit ekranlarını ve güvenlik kapılarını açıp motoru taklit ederek HTTP sözleşmesini sınamak.
- **Entegrasyon testi (`@SpringBootTest` + Testcontainers):** Gerçek yakıt ve gerçek veritabanıyla (PostgreSQL 18) pistte deneme yapmak.

---

## 2. Test Türleri Karşılaştırması

| Özellik | Birim Testi (JUnit + Mockito + AssertJ) | Dilim Testi (`@WebMvcTest` + MockMvc) | Entegrasyon Testi (`@SpringBootTest` + Testcontainers) |
|---|---|---|---|
| **Hız** | Milisaniyeler (en hızlı) | Saniyeler (orta) | En yavaş (Docker konteyneri + tam context) |
| **Spring Context** | Yok (`@ExtendWith(MockitoExtension.class)`) | Yalnızca Web/MVC + `@Import` edilen güvenlik sınıfları | Tam `ApplicationContext` |
| **Veritabanı** | Yok (Repository mock'lu) | Yok (Service mock'lu) | **Gerçek PostgreSQL 18** (`PostgreTestcontainersConfig`) |
| **Neyi kanıtlar?** | İş kuralları, kontrol sırası, hesaplamalar, durum makinesi | JSON serileştirme, `@Valid`, HTTP durum kodları, JWT filtresi, `@PreAuthorize`, `GlobalExceptionHandler` | Flyway V1–V6, Hibernate `validate`, dirty checking, `UNIQUE` kısıtı, `@Transactional(noRollbackFor)`, gerçek eşzamanlılık (`CountDownLatch`) |
| **Neyi kanıtlayamaz?** | Gerçek SQL, rollback, AOP proxy, DB kısıtları | Gerçek iş mantığı ve DB sorguları | Çok sayıda yazıldığında build süresini uzatır |

---

## 3. Projedeki Güncel Test Envanteri (Özet)

1. **Birim Testleri (Saf Java / Mockito):**
   - `OrderStatusTest`, `BusinessExceptionTest`, `LoginAttemptServiceTest`
   - `OrderServiceImplTest`, `PaymentServiceImplTest`, `ProductServiceImplTest`, `UserServiceImplTest`, `RefreshTokenServiceTest`
   - OAuth2 testleri: `OAuth2AccountServiceTest`, `OAuth2ExchangeCodeServiceTest`, `OAuth2LoginHandlersTest`, `AuthServiceImplExchangeTest`
   - `learning/*` (`BiletDurumuTest`, `IndirimHesaplayiciTest`, `KuponServisiTest`, `SepetTest`): projeden bağımsız öğrenme alıştırmaları.
2. **Web Dilim Testleri (`@WebMvcTest` + MockMvc):**
   - `OrderControllerHttpTest` (HTTP sözleşmesi, `@Valid`, hata dönüşümü, sayfalama)
   - `OrderControllerSecurityTest` (401/403, `@AuthenticationPrincipal`)
   - `OrderControllerJwtTest` (gerçek `JwtService` + `JwtFilter`)
   - `OrderControllerMethodSecurityTest` (AOP proxy + `@PreAuthorize` envanteri)
3. **Gerçek Veritabanı Entegrasyon Testleri (`AbstractIntegrationTest` + `@ServiceConnection`):**
   - `PostgreTestcontainersConfig.java`: `@TestConfiguration(proxyBeanMethods = false)` + `@ServiceConnection` ile `postgres:18` konteynerini başlatır ve Spring `DataSource` URL/kullanıcı/şifre bilgilerini otomatik bağlar (`application-test.properties` içindeki `DB_USERNAME=kullanilmiyor` yer tutucularını ezer).
   - `DatabaseMigrationTest`: PG 18 bağlantısı, Flyway **V1–V6** uygulaması, `AdminDataInitializer`.
   - **`GercekVeritabaniTest`** (4 kritik kanıt):
     1. `deleteUser` dirty checking + soft delete filtrelerinin gerçek DB'de çalıştığı (`:59-78`).
     2. Aynı kullanıcı adında `UNIQUE` ihlalinin `save()` anında fırladığı (`:82-92`).
     3. Refresh token replay'de `BusinessException` atılmasına rağmen `@Transactional(noRollbackFor)` sayesinde aile iptalinin **kalıcı** olduğu (`:96-108`).
     4. İki paralel thread (`CountDownLatch` + `ExecutorService`) aynı refresh token'la yarıştığında yalnızca birinin başarılı olup ailenin iptal edildiği (`:113-147`).

---

## 4. Dikkat Edilecek Noktalar ve Öneriler

- **`TrendyolApplicationTests.java`:** `@SpringBootTest` taşıyor ancak `AbstractIntegrationTest`'ten türemiyor (`@ActiveProfiles("test")` ve Testcontainers yok); yerel DB ve env olmadan kırılabilir. `AbstractIntegrationTest`'ten türetilmesi veya kaldırılması önerilir.
- **Test piramidi dengesi:** Proje sağlıklı bir piramit izlemektedir: çok sayıda hızlı birim testi, hedefli `@WebMvcTest` güvenlik/sözleşme testleri ve yalnızca gerçek DB/transaction gerektiren kritik kanıtlar için `GercekVeritabaniTest`.
- **İleride eklenebilecekler (öneri):** `@Version` (optimistic lock) stok çakışması ve 2 kalemli siparişte 2. üründe stok yetmeyince 1. ürünün stoğunun gerçekten rollback olduğunu kanıtlayan birer Testcontainers testi `GercekVeritabaniTest`'e çok yakışır.

---

## 5. Mülakat Soruları

1. **Birim testi ile entegrasyon testi arasındaki temel ödünleşim (trade-off) nedir?**
   Birim testleri çok hızlıdır ve hatanın yerini nokta atışı gösterir ama gerçek DB/Spring proxy davranışını sınamaz. Entegrasyon testleri gerçeği kanıtlar ama daha yavaştır.
2. **Testcontainers neden H2 bellek içi veritabanına tercih edilir?**
   H2, PostgreSQL'e özgü sözdizimini (`GENERATED BY DEFAULT AS IDENTITY`, `FOR UPDATE`, kısıt adları, `currentSchema`) birebir taklit edemez; Testcontainers üretimle aynı gerçek PostgreSQL 18 motorunda koşar.
3. **Spring Boot'ta `@ServiceConnection` ne işe yarar?**
   Testcontainers konteynerinin dinamik port ve bağlantı bilgilerini `@DynamicPropertySource` yazmadan doğrudan Spring `DataSource` bean'ine bağlar.

---

## 6. Kendini Sına

1. `RefreshTokenService`'teki `@Transactional(noRollbackFor = BusinessException.class)` satırı silinse bunu `RefreshTokenServiceTest` mi yakalar, `GercekVeritabaniTest` mi? Neden?
2. `@WebMvcTest(OrderController.class)` neden `SecurityConfig.class`'ı `@Import` ile açıkça eklemektedir?
3. `PostgreTestcontainersConfig`'te `@ServiceConnection` olmasaydı testler veritabanı bağlantısını nasıl bulurdu?

---

## 7. Alıştırma

`GercekVeritabaniTest.java:113-147` (`paralelYenileme_yalnizcaBiriBasarili`) metodunu okuyun ve `CountDownLatch hazir(2)` ile `basla(1)` bariyerlerinin neden iki ayrı sayaç olarak kurulduğunu adım adım kâğıt üzerinde çizin. (Tek latch kullanılsaydı iki thread aynı milisaniyede çarpışmayı garanti edebilir miydi?)

---

## 8. Kendi Cümlelerinle

**4–5 cümleyle** özetleyin: *"Bu projede neden tek tip test yerine birim testi, `@WebMvcTest` ve Testcontainers entegrasyon testi birlikte kullanılıyor; her biri diğerinin göremediği hangi hatayı yakalar?"*

---

## Cevaplar

1. `GercekVeritabaniTest.tekrarKullanim_aileIptaliKalici` (`:96-108`) yakalar. Çünkü `RefreshTokenServiceTest` saf Mockito birim testidir; Spring `@Transactional` proxy'si ve gerçek DB rollback'i çalışmaz.
2. `@WebMvcTest` yalnızca MVC katmanını (controller, advice, filtreler) yükler; özel `@Configuration` sınıflarını (`SecurityConfig`) otomatik yüklemez, bu yüzden `@Import` gerekir.
3. `@DynamicPropertySource` metoduyla `spring.datasource.url/username/password` özelliklerinin elle `postgres.getJdbcUrl()` vb. değerlere bağlanması gerekirdi.
