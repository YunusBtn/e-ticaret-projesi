# Sözlük

Her modülde geçen yeni terimler alfabetik olarak biriktirilir. (Son güncelleme: Modül 11)

| Terim | Açıklama | Modül |
|---|---|---|
| Annotation processor | Derleme sırasında anotasyonlara bakıp kod üreten araç (Lombok, MapStruct). | 01 |
| Anonimleştirme | Soft-delete edilen kullanıcının kişisel verilerini (`username`, `email`, şifre) rastgele değerlerle ezmek. | 08 |
| AOP Proxy | Metot çağrısının önüne/arkasına davranış (ör. `@PreAuthorize`, `@Transactional`) ekleyen vekil nesne. | 05 |
| Atomik koşullu UPDATE | `UPDATE ... WHERE koşul` ile kontrol ve güncellemeyi DB'de tek bölünmez adımda yapmak (yarış koruması). | 06 |
| Auditing | Kaydın ne zaman oluşturulduğu/değiştirildiği bilgisinin otomatik tutulması (`@CreatedDate`, `@LastModifiedDate`). | 03 |
| Authentication (Kimlik Doğrulama) | İsteği yapanın kim olduğunu doğrulama süreci (başarısızsa 401). | 05 |
| `@AuthenticationPrincipal` | `SecurityContext` içindeki doğrulanmış kullanıcı nesnesini (`UserPrincipal`) controller parametresine enjekte eden anotasyon. | 09 |
| Authorization (Yetkilendirme) | Kimliği bilinen kullanıcının ilgili kaynağa/işleme yetkisi olup olmadığını denetleme (başarısızsa 403). | 05 |
| Auto-configuration | Spring Boot'un classpath'e bakıp bean'leri kendiliğinden kurması. | 01 |
| Base64 | İkili veriyi metin olarak yazma biçimi; JWT anahtarı bu biçimde verilir. | 01 |
| BCrypt | Tuzlamalı ve maliyet faktörlü tek yönlü şifre özetleme (hashing) algoritması. | 05 |
| Bean Validation | `@Valid`, `@NotBlank`, `@Positive` gibi anotasyonlarla DTO alanlarını deklaratif doğrulama standardı. | 04 |
| Bearer Token | `Authorization: Bearer <token>` başlığında taşınan, "taşıyanın yetkili sayıldığı" kimlik bileti. | 05 |
| BOM (Bill of Materials) | Birbiriyle uyumlu kütüphane sürümlerinin merkezi listesi; Boot'un parent POM'u bunu sağlar. | 01 |
| Brute Force (Kaba Kuvvet) | Çok sayıda hızlı şifre denemesiyle hesabı ele geçirmeye çalışan saldırı türü. | 06 |
| Builder deseni | Nesneyi `X.builder().a(..).b(..).build()` ile okunaklı kurma; Lombok `@Builder` üretir. | 03 |
| Bulk (toplu) güncelleme | Entity yüklemeden doğrudan SQL UPDATE çalıştıran sorgu; auditing ve `@Version` devreye girmez. | 03 |
| Caffeine | Java için yüksek performanslı, TTL ve boyut sınırlı bellek içi önbellek (cache) kütüphanesi. | 06 |
| Cascade | Üst entity'ye yapılan işlemin (kaydet, sil) alt entity'lere de uygulanması. | 03 |
| Checksum | Bir dosyanın parmak izi; Flyway uygulanmış migration'ın değişip değişmediğini bununla anlar. | 02 |
| CHECK kısıtı | Bir kolonun değerinin belirli bir koşulu/kümeyi sağlamasını zorlayan veritabanı kuralı. | 02 |
| `CommandLineRunner` | Spring Boot uygulaması tamamen ayağa kalktıktan hemen sonra çalışan başlangıç arayüzü. | 10 |
| Commit | Transaction'ı bitirip değişiklikleri kalıcı yapma. | 03 |
| Component scan | Belirli paketlerdeki `@Component/@Service` vb. sınıfları otomatik bulma. | 01 |
| `@ConditionalOnProperty` | Bir bean'in yalnızca belirli bir yapılandırma özelliği eşleşirse oluşturulmasını sağlayan anotasyon. | 10 |
| Constraint (kısıt) | Veritabanının veriyi doğrulayan kuralı: PK, UNIQUE, FK, CHECK, NOT NULL. | 02 |
| Correlation ID (`X-Request-Id`) | Tek bir isteğin tüm loglarını ve servis geçişlerini birbiriyle ilişkilendiren benzersiz istek kimliği. | 10 |
| CSRF | Tarayıcının oturum cookie'sini otomatik göndermesini sömüren saldırı; stateless JWT API'lerde kapalı tutulur. | 05 |
| `DataIntegrityViolationException` | Veritabanı kısıt ihlallerini (UNIQUE, CHECK, FK, NOT NULL) saran Spring istisnası. | 08 |
| `ddl-auto=validate` | Hibernate'in şemayı değiştirmeden yalnızca entity'lerle uyumunu doğrulaması. | 01 |
| Derived query (türetilmiş sorgu) | Metot adından (`findByNameAndAge`) otomatik üretilen Spring Data sorgusu. | 03 |
| Dirty checking | Hibernate'in transaction içinde değişen entity'yi fark edip UPDATE yazması. | 03 |
| DTO (Data Transfer Object) | Katmanlar arası ve HTTP istemcisiyle veri taşımak için kullanılan, entity'den ayrı nesne. | 04 |
| EAGER | İlişkinin her seferinde birlikte yüklenmesi. | 03 |
| `@EntityGraph` | Bir sorguda hangi ilişkilerin JOIN ile birlikte getirileceğini belirten anotasyon (N+1 çözümü). | 03 |
| Entity | Bir veritabanı tablosuna eşlenen Java sınıfı (`@Entity`). | 03 |
| Enumeration Koruması | Başkasına ait kaynak ile var olmayan kaynak için aynı 404 cevabını vererek ID keşfini önlemek. | 07 |
| `EnumType.STRING` | Enum'ın veritabanına adıyla yazılması (ORDINAL'ın sessiz kayma riskine karşı). | 03 |
| Fail fast | Yanlış yapılandırmada sessizce devam etmek yerine hemen hata verip durmak. | 01 |
| Filter Chain (Filtre Zinciri) | HTTP isteğinin controller'a ulaşmadan önce sırayla geçtiği güvenlik/işlem filtreleri dizisi. | 05 |
| Flush | Bekleyen entity değişikliklerini SQL olarak veritabanına göndermek (commit değildir). | 03 |
| Flyway | Şema değişikliklerini numaralı SQL dosyalarıyla uygulayan migration aracı. | 02 |
| `flyway_schema_history` | Flyway'in hangi migration'ların uygulandığını (ve checksum'larını) tuttuğu tablo. | 02 |
| Foreign key (FK) | Bir kolonun başka tablodaki var olan bir kayda bağlanmasını zorlayan kısıt. | 02 |
| IDENTITY | Veritabanının otomatik artan ID üretmesi (`GENERATED ... AS IDENTITY`). | 02 |
| Immutability (değiştirilemezlik) | Uygulanmış migration'ın asla düzenlenmemesi, düzeltmenin yeni migration'la yapılması kuralı. | 02 |
| Index (indeks) | Aramayı hızlandıran, yazmayı biraz yavaşlatan veri yapısı; FK için PostgreSQL otomatik açmaz. | 02 |
| JPA / Hibernate | JPA nesne-ilişkisel eşleme standardı; Hibernate onun uygulaması. | 03 |
| JPQL | JPA'nın tablolar yerine entity'ler üzerinde çalışan sorgu dili (`@Query` içinde). | 03 |
| JWT (JSON Web Token) | İmzalı, kendi kendine doğrulanabilen (`header.payload.signature`) kimlik belirteci. | 05 |
| LAZY | İlişkinin yalnızca erişildiğinde yüklenmesi. | 03 |
| `LazyInitializationException` | Transaction bittikten sonra LAZY ilişkiye dokunulunca alınan hata. | 03 |
| Lifecycle callback | Entity yaşam döngüsü olaylarında (`@PrePersist`, `@PreUpdate`) çalışan metot. | 03 |
| `Locale.ROOT` | Dil/bölge bağımsız metin dönüşümü (Türkçe `I → ı` hatasını önlemek için). | 08 |
| Log Injection (CRLF) | İstemciden gelen veriye yeni satır karakteri ekleyerek sunucu loglarını manipüle etme saldırısı. | 10 |
| Lombok | Getter/setter/constructor gibi tekrar eden kodu derleme zamanında üreten kütüphane. | 01 |
| Lost update | İki işlemin aynı veriyi okuyup birinin diğerinin yazdığını ezmesi. | 03 |
| `@MappedSuperclass` | Kendi tablosu olmayan, alanlarını alt entity'lere kalıtan taban sınıf. | 03 |
| MapStruct | Entity ↔ DTO dönüşüm kodunu derleme zamanında üreten kütüphane. | 01 |
| Mass Assignment | İstemcinin göndermemesi gereken alanları (`role`, `id`) JSON'a ekleyerek nesneye bağlatması zafiyeti. | 04 |
| Maven | Bağımlılıkları indiren ve projeyi derleyen/paketleyen araç. | 01 |
| MDC (Mapped Diagnostic Context) | SLF4J/Logback'in her thread'e özel tuttuğu ve tüm log satırlarına otomatik eklediği anahtar-değer bağlamı. | 10 |
| Migration | Veritabanı şemasında yapılan numaralı ve sıralı değişiklik dosyası. | 02 |
| MockMvc | Sunucu portu açmadan Spring MVC ve güvenlik filtresi üzerinden HTTP isteği simüle eden test aracı. | 11 |
| N+1 problemi | 1 liste sorgusu + her eleman için ek bir ilişki sorgusu çalışması. | 03 |
| `noRollbackFor` | Belirli bir `RuntimeException` atıldığında `@Transactional`'ın veritabanı değişikliklerini geri almamasını sağlayan ayar. | 06 |
| `NUMERIC(p,s)` | Kesin ondalık sayı tipi (para için uygun); p toplam basamak, s virgülden sonraki basamak. | 02 |
| OpenAPI / Swagger | REST API uçlarını ve şemalarını tanımlayan standart (OpenAPI) ve interaktif test arayüzü (Swagger UI). | 09 |
| `open-in-view=false` | Hibernate oturumunun controller/JSON aşamasında açık kalmasını kapatarak DB bağlantısının erken serbest bırakılması. | 09 |
| Optimistic locking (iyimser kilit) | `@Version` ile çakışmayı kilitlemeden, güncelleme anında tespit etme. | 03 |
| Ortam değişkeni (environment variable) | İşletim sisteminin/konteynerin uygulamaya verdiği ayar değeri; sırlar için kullanılır. | 01 |
| Oversell | Stoktan fazla satış yapılması. | 03 |
| Owning side / inverse side | İlişkide FK'yı tutan taraf (owning) ve `mappedBy` ile işaret eden karşı taraf (inverse). | 03 |
| `Pageable` | Spring Data'nın sayfa numarası, sayfa boyutu ve sıralama bilgisini taşıyan arayüzü. | 09 |
| Persistence context | JPA'nın yönettiği entity'leri bellekte izlediği alan; dirty checking buradan yapılır. | 03 |
| Pessimistic locking (kötümser kilit) | `SELECT ... FOR UPDATE` ile satırları önceden kilitleme. | 03 |
| `pom.xml` | Maven'ın proje tarif dosyası (bağımlılıklar, derleme ayarları). | 01 |
| `@PreAuthorize` | Metot çağrılmadan önce SpEL ifadesiyle (`hasRole('ADMIN')`) yetki denetleyen anotasyon. | 05 |
| Profil (profile) | Ortama özel ayar seti (dev, test, prod); `SPRING_PROFILES_ACTIVE` ile seçilir. | 01 |
| Propagation (`REQUIRED`) | `@Transactional` metot başka bir `@Transactional` metodu çağırdığında mevcut transaction'a katılması kuralı. | 07 |
| Refresh Token Rotasyonu | Her yenilemede eski refresh token'ı tek kullanımlık olarak tüketip aynı aileyle yenisini üretme deseni. | 06 |
| Relaxed binding | `SPRING_DATASOURCE_URL` gibi ortam değişkeni adının `spring.datasource.url` ayarına eşlenmesi. | 01 |
| Replay Attack (Yeniden Kullanım) | Daha önce kullanılmış bir token'ın çalınıp tekrar gönderilmesi saldırısı. | 06 |
| Repository | Veritabanı erişim arayüzü; Spring Data uygulamasını kendisi üretir. | 03 |
| `@RestControllerAdvice` | Tüm controller'lardan fırlatılan istisnaları merkezi olarak yakalayıp JSON'a çeviren bileşen. | 04 |
| Roll-forward | Hatayı geri alarak değil, yeni bir ileri migration'la düzeltme yaklaşımı. | 02 |
| Scope (bağımlılık kapsamı) | Bir kütüphanenin hangi aşamada kullanılacağı: compile, runtime, test, optional. | 01 |
| Secret (sır) | Şifre, anahtar gibi sızmaması gereken değer. | 01 |
| `SecureRandom` | Token/anahtar üretimi için kullanılan kriptografik olarak tahmin edilemez rastgele sayı üreteci. | 06 |
| `SecurityContextHolder` | Geçerli isteğin kimlik bilgisini (`Authentication`) tutan thread-local bağlam. | 05 |
| Self-invocation | Bir sınıfın kendi metodunu `this` üzerinden çağırması; Spring AOP proxy'sini (`@Transactional`, `@PreAuthorize`) atlar. | 07 |
| `@ServiceConnection` | Testcontainers konteynerinin bağlantı ayarlarını Spring Boot `DataSource`'una otomatik bağlayan anotasyon. | 11 |
| SHA-256 | Sabit 256-bit (64 hex karakter) özet üreten tek yönlü deterministik hash algoritması. | 06 |
| Slice Test (Dilim Testi) | Uygulamanın tamamı yerine yalnızca bir katmanını (`@WebMvcTest` gibi) ayağa kaldıran orta hızlı test. | 11 |
| Soft delete | Kaydı fiziksel silmek yerine `deleted_at` doldurarak "silinmiş" işaretlemek. | 03 |
| Starter | Bir işi yapmak için gereken kütüphane demetini tek bağımlılıkla getiren Boot paketi. | 01 |
| State Machine (Durum Makinesi) | Bir varlığın yalnızca tanımlı kurallara göre bir durumdan diğerine geçebilmesi (`OrderStatus.canTransitionTo`). | 07 |
| Testcontainers | Entegrasyon testleri için gerçek veritabanı/servis Docker konteynerlerini otomatik başlatıp kapatan kütüphane. | 11 |
| Thin Controller | İş kuralı barındırmayan; yalnızca HTTP bağlama, doğrulama ve servis yönlendirmesi yapan ince controller. | 09 |
| `ThreadLocal` | Her iş parçacığına (thread) kendi bağımsız değişken kopyasını sağlayan Java mekanizması. | 10 |
| `TIMESTAMP(6)` | Mikrosaniye hassasiyetli, saat dilimsiz zaman damgası tipi (Java'da `LocalDateTime`). | 02 |
| Token Ailesi (Family) | Tek bir login oturumundan türeyen tüm rotasyonlu refresh token'ları bağlayan ortak `family_id`. | 06 |
| Transaction | Ya hep ya hiç çalışan işlem birimi; hata olursa değişiklikler geri alınır. | 03 |
| UNIQUE kısıtı | Aynı değerin iki satırda bulunmasını engelleyen kısıt; yarış durumlarına karşı da korur. | 02 |
| `@Version` | Her güncellemede artan sürüm sütunu; eşzamanlı çakışmayı yakalamak için. | 03 |
| Yer tutucu (`${...}`) | Ayar değerini başka bir kaynaktan (çoğunlukla ortam değişkeni) alma sözdizimi; `:` sonrası varsayılandır. | 01 |
