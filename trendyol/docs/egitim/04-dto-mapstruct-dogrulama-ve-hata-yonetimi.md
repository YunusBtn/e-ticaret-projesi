# Modül 04 — DTO, MapStruct, Doğrulama ve Hata Yönetimi

**Derinlik:** orta. DTO ve mapper sınıfları özet ("ne işe yarar, neden var, dikkat noktası") seviyesinde tutulmuştur; doğrulama kuralları ve `GlobalExceptionHandler` hata yönetimi akışı daha ayrıntılı incelenmiştir.
**Dosyalar:** `dto/**` (16 sınıf), `mapper/**` (5 arayüz), `exception/BusinessException`, `ErrorResponse`, `ErrorType`, `GlobalExceptionHandler`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Restoranın mutfağı (veritabanı/entity) ile müşteri salonu (HTTP istemcisi) arasında **garson ve menü** bulunur:
- **DTO (Data Transfer Object):** Müşteriye verilen menü ve müşteriden alınan sipariş fişidir. Müşteri mutfaktaki tencereyi (`User.password`, `Product.version`, `User.deletedAt`) doğrudan görmez ve değiştiremez.
- **MapStruct:** Mutfak tabağı ile servis tabağı arasındaki **aktarma kuralıdır** (entity ↔ DTO).
- **Doğrulama (Bean Validation):** Garsonun fişi mutfağa göndermeden önce kontrol etmesidir ("adet 0 veya negatif olamaz").
- **`GlobalExceptionHandler`:** Mutfakta veya salonda bir sorun çıktığında müşteriye tek tip, anlaşılır bir cevap götüren **kriz masasıdır** (yığın izini veya veritabanı hatasını müşteriye sızdırmaz).

---

## 2. Kavramlar

### 2.1 DTO neden vardır? (Entity neden doğrudan dönülmez?)
1. **Güvenlik (aşırı veri sızdırma ve Mass Assignment):**
   - `User` entity'si doğrudan dönülseydi `password` hash'i veya `deletedAt` alanı dışarı sızabilirdi.
   - `User` entity'si doğrudan `@RequestBody` olarak alınsaydı, kötü niyetli bir istemci JSON içine `"role": "ADMIN"` veya `"id": 1` ekleyerek yetki yükseltebilirdi (**Mass Assignment** saldırısı). Bu projede `RegisterRequest` içinde `role` alanı **yoktur** (`RegisterRequest.java:8-24`), yalnızca yöneticiye açık `UserCreateRequest` içinde vardır (`UserCreateRequest.java:24`).
2. **Esneklik ve sözleşme kararlılığı:** Veritabanı tablosu değiştiğinde API sözleşmesi bozulmaz.
3. **LAZY yükleme tuzakları:** Entity doğrudan Jackson'a (JSON serileştirici) verilirse LAZY ilişkilere dokunup `LazyInitializationException` veya sonsuz döngü üretebilir.

### 2.2 Bean Validation (`@Valid`)
- `jakarta.validation.constraints.*` anotasyonları (`@NotBlank`, `@NotNull`, `@Size`, `@Positive`, `@Email`, `@DecimalMin`) DTO alanlarına konur.
- **Önemli:** DTO üzerine anotasyon koymak tek başına yetmez; controller metodunda parametrenin başına **`@Valid`** yazılmalıdır (ör. `OrderController.java:31`). `@Valid` unutulursa kurallar hiç çalışmaz.
- **İç içe doğrulama (`@Valid` liste üzerinde):** `OrderRequest.java:14` `items` listesinin üzerinde de `@Valid` taşır. Bu satır olmasaydı `@NotEmpty` çalışır ama listedeki her bir `OrderItemRequest` içindeki `@NotNull` ve `@Positive` **hiç çalışmazdı**.

### 2.3 MapStruct ve Lombok uyumu
- MapStruct, derleme zamanında (compile-time) düz Java `get/set` çağrıları üreten bir kod üreticisidir. Çalışma zamanında reflection kullanmaz, bu yüzden hızlıdır ve alan adı hatalarını **derleme anında** yakalar.
- `@Mapper(componentModel = "spring")`: üretilen sınıfı Spring bean'i yapar; servisler doğrudan constructor ile enjekte edebilir.
- **Bozulursa:** `pom.xml`'deki `lombok-mapstruct-binding` eksikse MapStruct, Lombok'un ürettiği getter/builder'ları göremeyebilir (bkz. Modül 01).

### 2.4 Merkezi hata yönetimi (`@RestControllerAdvice`)
- Her controller metodunda `try-catch` yazmak yerine tüm istisnalar tek bir sınıfta (`GlobalExceptionHandler`) toplanır.
- İstemci her hata durumunda aynı JSON yapısını (`ErrorResponse`) alır: `timestamp`, `status`, `message`, `error`, `path` (ve doğrulama hatalarında `fieldErrors`).
- **Güvenlik kuralı:** Beklenmeyen sistem hataları (`Exception.class`) sunucu loguna tam detayıyla yazılır, ancak istemciye yalnızca genel `"Beklenmeyen bir hata oluştu"` mesajı döner (`GlobalExceptionHandler.java:37-41`).

---

## 3. Kod turu

### 3.1 DTO sınıfları (`dto/**`) — özet tablo

| Paket | Sınıflar | Görevi ve dikkat edilecek nokta |
|---|---|---|
| `dto/auth` | `RegisterRequest`, `LoginRequest`, `RefreshRequest`, `AuthResponse` | Kayıt, giriş ve token yenileme sözleşmeleri. `RegisterRequest`'te `role` yok (güvenlik). `RefreshRequest` `min=10, max=200` sınırlar (`RefreshRequest.java:11`). |
| `dto/order` | `OrderRequest`, `OrderItemRequest`, `OrderResponse`, `OrderItemResponse` | `OrderRequest` üzerinde `@NotEmpty` + `@Valid` (`OrderRequest.java:13-14`). `OrderItemRequest`'te `quantity` `@Positive` (`OrderItemRequest.java:15`) — 0 ve negatif reddedilir. |
| `dto/payment` | `PaymentRequest`, `PaymentResponse` | `amount` `@Positive` (`PaymentRequest.java:17`), `method` `PaymentMethod` enum'u (`:21`). |
| `dto/product` | `ProductRequest`, `ProductResponse` | `price` `@DecimalMin(value="0.0", inclusive=false)` (`ProductRequest.java:20`) → 0.0 geçersizdir. `stockQuantity` `@PositiveOrZero` (`:26`) → 0 geçerli, negatif yasak. |
| `dto/user` | `UserCreateRequest`, `UserUpdateRequest`, `UserResponse` | `UserCreateRequest` admin içindir ve `role` içerir (`:24`). `UserUpdateRequest` şifre içermez (`:10-21`). |
| `dto/notification` | `NotificationResponse` | `boolean isRead` (`NotificationResponse.java:14`) alanına dikkat (Bölüm 7). |
| `dto/common` | `PageResponse<T>` | Spring'in karmaşık `Page<T>` JSON'ı yerine sadeleştirilmiş sayfa zarfı (`content`, `page`, `size`, `totalPages`, `totalElements`, `first`, `last`). |

### 3.2 Mapper arayüzleri (`mapper/**`)

Tüm mapper'lar `@Mapper(componentModel = "spring")` kullanır:

| Mapper | Ne yapar | Özel eşleme |
|---|---|---|
| `NotificationMapper` | `Notification` → `NotificationResponse` | Alan adları birebir aynı (`NotificationMapper.java:8-9`). |
| `OrderMapper` | `Order` → `OrderResponse`, `OrderItem` → `OrderItemResponse` | `user.id` → `userId`, `user.username` → `username`, `orderItems` → `items` (`OrderMapper.java:13-15`); `product.id` → `productId`, `product.name` → `productName` (`:19-20`). |
| `PaymentMapper` | `Payment` → `PaymentResponse` | `order.id` → `orderId` (`PaymentMapper.java:10`). |
| `ProductMapper` | `ProductRequest` → `Product`, `Product` → `ProductResponse` | Oluşturmada `id`, `version`, `createdAt` DTO'da olmadığı için boş kalır. |
| `UserMapper` | `UserCreateRequest` → `User`, `User` → `UserResponse` | Oluşturmada `role` ve `password` serviste ayrıca set edilir (`UserServiceImpl.java:54-56`). |

### 3.3 Hata altyapısı (`exception/**`) — ayrıntılı inceleme

1. **`ErrorType.java`** (`:7-34`): 17 adet iş/HTTP hata sabiti tanımlar (`NOT_FOUND` 404, `DUPLICATE_ENTRY` 409, `INSUFFICIENT_STOCK` 409, `CONCURRENT_UPDATE` 409, `TOO_MANY_REQUESTS` 429 vb.). Her sabitin varsayılan Türkçe mesajı ve `HttpStatus` değeri vardır.
2. **`BusinessException.java`** (`:6-22`): `RuntimeException` alt sınıfıdır (unchecked exception → `@Transactional` içinde atıldığında transaction otomatik rollback olur). İki kurucusu vardır:
   - `BusinessException(ErrorType)` (`:10-13`): yalnızca enum mesajını kullanır.
   - `BusinessException(ErrorType, String detail)` (`:15-19`): **`errorType.getMessage() + detail`** yapar (`:16`). **Ayraç yoktur!** (Açık bulgu, Bölüm 6.)
3. **`ErrorResponse.java`** (`:11-19`): Hata cevabının JSON şeması (`timestamp`, `status`, `message`, `error`, `path`, `fieldErrors`).
4. **`GlobalExceptionHandler.java`** (`:29-134`):
   - `:32-35` `handleBusinessException`: `ErrorType`'taki HTTP status ile `ex.getMessage()` döner.
   - `:37-41` `handleGeneric`: yakalanmamış tüm hataları `log.error` ile kaydeder, istemciye 500 `INTERNAL_ERROR` döner (bilgi sızdırmaz).
   - `:44-48` `handleTypeMismatch`: örn. `/api/orders/get/abc` veya `?newStatus=ABC` gibi tür dönüşümü hatalarında 400 döner ve parametre adını (`ex.getName()`) yazar.
   - `:50-55` `handleAuthenticationRequired`: filtre zincirinden `RestAuthenticationEntryPoint` aracılığıyla yönlendirilen 401 hatalarını karşılar.
   - `:58-62` `handleOptimisticLock`: `@Version` çakışmasını 409 `CONCURRENT_UPDATE` yapar.
   - `:64-69` `handleAuthFailure`: `BadCredentialsException` ve `UsernameNotFoundException` ikisini birden **aynı 401** (`"Kullanıcı adı veya şifre hatalı"`) cevabına çevirir (kullanıcı adı varlığı sızdırılmaz).
   - `:72-90` HTTP sözleşme hataları: 404 (`NoResourceFoundException`), 400 (`HttpMessageNotReadableException`, `MissingServletRequestParameterException`), 405 (`HttpRequestMethodNotSupportedException`), 415 (`HttpMediaTypeNotSupportedException`).
   - `:93-99` `handleAccessDenied`: 403 `ACCESS_DENIED` döner; `:96-97`'de kullanıcı adını loglar (Faz 9 Observability için bilinçli erteleme).
   - `:101-119` `handleValidationErrors`: `MethodArgumentNotValidException` yakalar, `FieldError` listesini `fieldErrors` map'ine doldurup 400 döner.

---

## 4. Akış (doğrulama ve hata yakalama sırası)

```text
İstemci HTTP isteği (ör. POST /api/orders/create)
  ├─ 1. Content-Type JSON değil       → HttpMediaTypeNotSupportedException (415)
  ├─ 2. JSON sözdizimi bozuk          → HttpMessageNotReadableException (400)
  ├─ 3. Yol/sorgu parametresi dönüşmez → MethodArgumentTypeMismatchException (400)
  ├─ 4. @Valid başarısız              → MethodArgumentNotValidException (400 + fieldErrors)
  ├─ 5. @PreAuthorize yetkisiz        → AccessDeniedException (403)
  └─ 6. İş kuralı hatası              → BusinessException(ErrorType, ...) (400/404/409/429)
         │
         ▼
  GlobalExceptionHandler → ErrorResponse JSON
```

**Kritik gözlem:** 3. adım (parametre dönüşümü) ve 4. adım (`@Valid`) Spring MVC içinde, metot güvenliği (`@PreAuthorize`) AOP vekilinden **önce** çalışır (`OrderControllerHttpTest.java:206-212`). Bu yüzden yetkisiz bir kullanıcı geçersiz bir parametre gönderirse `403` değil `400` alır.

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Hata gövdesi standardı | Özel `ErrorResponse` sınıfı | RFC 7807 / RFC 9457 `ProblemDetail` | Spring Boot 3+ yerleşik `ProblemDetail` sunar; ancak özel `ErrorResponse` da sektörde çok yaygındır. |
| DTO mapping | MapStruct (derleme zamanı) | Elle mapping veya ModelMapper | ModelMapper reflection kullandığı için yavaş ve hataya açıktır; MapStruct + elle mapping sektörde standarttır. |
| DTO kurucu/erişimci | Karışık (`@Data` ve `@Getter/@Builder`) | Java `record` (Java 16+) | Java 21 projesinde immutable DTO'lar için `record` sade bir alternatiftir; Lombok `@Getter/@Builder` da yaygındır. |
| Hata mesajı birleştirme | String birleştirme (`ErrorType + detail`) | `MessageSource` (i18n) veya şablon mesaj | Çok dilli uygulamalarda `messages.properties` kullanılır. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **`BusinessException` detay mesajı birleştirme tutarsızlığı (açık bulgu):** `BusinessException.java:16` `errorType.getMessage() + detail` yapar (arada boşluk veya tire yoktur). Bu yüzden çağıranların bir kısmı `"- "` veya `" - "` öneki eklemiş (`OrderServiceImpl.java:124,176`, `PaymentServiceImpl.java:64`, `UserServiceImpl.java:129,133`), bir kısmı eklememiştir (`AuthService.java:38` → `"Kayıt zaten mevcutKullanıcı adı"`, `ProductServiceImpl.java:94` → `"Yetersiz stokürün: ..."`). | **Açık bulgu.** Kurucunun kendisi çift tire üretmiyor, ancak hiç ayraç koymadığı için kelimeler bitişiyor ve çağıranlar tutarsız önekler kullanıyor. | Kurucuda tek bir standart ayraç kullanılmalıdır (ör. `errorType.getMessage() + ": " + detail`) ve çağıranlardaki `"- "` önekleri temizlenmelidir. |
| 2 | `handleAccessDenied` kullanıcı adını logluyor (`GlobalExceptionHandler.java:97`) | **Bilinçli erteleme [Faz 9 Observability].** | Üretim loglarında PII/kimlik politikasına göre gözden geçirilecektir. |
| 3 | `fieldErrors.put(...)` aynı alanda birden fazla ihlalde sonuncuyu yazar (`GlobalExceptionHandler.java:107`) | Düşük risk. | İhtiyaç olursa `List<String>` değer veya `merge` kullanılabilir. |
| 4 | `RegisterRequest` ve `UserCreateRequest`'te `email` ve `username` için DB kolon sınırına (`255`) uygun `@Size(max=255)` yalnızca `username` için var (`max=50`), `email`'de `@Size(max=...)` yok. | Düşük risk (çok uzun e-posta DB `VARCHAR(255)` hatasıyla 500 üretebilir). | `@Size(max = 255)` eklenmesi önerilir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- **Yanıltıcı yorum:** `ProductRequest.java:15-17` içinde `description` alanı `@NotBlank` taşıdığı halde 17. satırda `// zorunlu değil, bu yüzden @NotBlank yok, sadece uzunluk sınırı var` yorumu kalmıştır (kod ile yorum çelişiyor).
- **Tutarsız şifre sınırı:** `LoginRequest.java:15` ve `RegisterRequest.java:17` `min = 6, max = 50` iken `UserCreateRequest.java:21` yalnızca `min = 6` kontrolü yapar (BCrypt 72 byte sınırına karşı `max` eklemek tutarlı olur).
- **`ErrorResponse.fieldErrors` null serileştirme:** Doğrulama dışı hatalarda JSON'da `"fieldErrors": null` alanı çıkar; `@JsonInclude(JsonInclude.Include.NON_NULL)` ile gizlenebilir.
- **`NotificationResponse.isRead`:** İlkel `boolean isRead` (`NotificationResponse.java:14`) Jackson tarafından getter adına (`isRead()`) göre JSON'da `"read"` olarak serileştirilebilir (⚠️ doğrulanmalı: Jackson varsayılan JavaBean kuralı); entity'de `Boolean isRead` (`Notification.java:29`) kullanılmıştır.
- **Karışık Lombok stili:** Bazı request DTO'larında `@Data`, bazılarında `@Getter/@Setter` kullanılmıştır.

---

## 8. İlgili testler

| Test | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|
| `OrderControllerHttpTest` (18 test, `@WebMvcTest`) | `@Valid` kurallarını (boş `items`, `null items`, `items[0].quantity=0`, eksik alt alanlar), bozuk JSON (400), yanlış `Content-Type` (415), yanlış HTTP metodu (405), parametre tip uyuşmazlığı (400), eksik parametre (400), `ErrorType` → HTTP status eşlemesini, `OptimisticLockingFailureException` → 409 dönüşümünü ve 500 hatasında iç detayın sızmadığını kanıtlar. | Diğer controller'ların (`Auth`, `Product`, `User`, `Payment`) DTO kurallarını sınamaz; MapStruct mapper'ları için ayrıca birim testi yoktur. |

---

## 9. Mülakat soruları

1. **DTO neden kullanılır; entity doğrudan controller'dan dönülürse ne olur?**
   Hassas alanlar (şifre hash'i) sızabilir, Mass Assignment riski oluşur, LAZY alanlar `LazyInitializationException` veya sonsuz JSON döngüsü üretebilir ve DB şeması API'ye sıkı sıkıya bağlanır.
2. **`OrderRequest` içindeki `List<OrderItemRequest>` üzerinde `@Valid` unutulursa ne olur?**
   Listenin kendisindeki `@NotEmpty` çalışır ama liste elemanlarının içindeki `@NotNull` ve `@Positive` doğrulamaları çalışmaz.
3. **MapStruct ile ModelMapper arasındaki temel fark nedir?**
   MapStruct derleme zamanında düz Java kodu üretir (hızlıdır, hataları derlemede yakalar). ModelMapper çalışma zamanında reflection kullanır.
4. **`GlobalExceptionHandler` içinde `BadCredentialsException` ve `UsernameNotFoundException` neden aynı mesajla yakalanır?**
   Kullanıcı adı enumeration'ını önlemek için: saldırgan hangi kullanıcı adlarının sistemde kayıtlı olduğunu hata mesajı farkından anlayamamalıdır.
5. **500 `INTERNAL_ERROR` cevabında neden `ex.getMessage()` istemciye dönülmez?**
   SQL sorgusu, tablo adı, sunucu yolu veya yığın izi gibi iç sistem bilgilerinin saldırgana sızmasını engellemek için; detaylar yalnızca sunucu loguna yazılır.

---

## 10. Kendini sına

1. `BusinessException(ErrorType.NOT_FOUND, "Sipariş bulunamadı, id: 10")` çağrısı şu an `ex.getMessage()` olarak tam olarak ne üretir? Neden?
2. Bir `RegisterRequest` JSON'una `"role": "ADMIN"` eklenirse kullanıcı admin olur mu? Neden?
3. `UserController` veya `OrderController` ucuna yetkisiz bir kullanıcı geçersiz formatta bir path parametresi gönderirse (`GET /api/orders/get/abc` gibi veya `PATCH /api/orders/10/status?newStatus=ABC`) neden 403 yerine 400 alır?
4. `GlobalExceptionHandler` içinde `@Valid` hatası yakalandığında `ErrorResponse` içindeki hangi ek alan dolar?
5. `ProductRequest`'te `price = 0.0` gönderilirse kabul edilir mi? Hangi anotasyon bunu belirler?

---

## 11. Alıştırma

**Tahmin et, sonra dene (deneyden sonra değişiklikleri geri alın):**

1. `OrderRequest.java:14` satırındaki `@Valid` anotasyonunu geçici olarak yorum satırına alın.
2. **Önce yazılı tahmin edin:** `OrderControllerHttpTest` çalıştırıldığında hangi test(ler) kalır ve neden?
3. Testi çalıştırıp sonucu gözlemleyin, ardından `@Valid` anotasyonunu **geri açın**.

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Bu projede dış dünyadan gelen bir JSON isteği controller'a ulaşırken hangi doğrulamalardan geçer, neden doğrudan entity kullanılmaz ve bir iş hatası ya da sistem hatası oluştuğunda istemciye nasıl tutarlı bir cevap dönülür?"*

---

## Cevaplar

1. `"Kayıt bulunamadıSipariş bulunamadı, id: 10"` üretir. Çünkü `BusinessException.java:16` `errorType.getMessage() + detail` yapar, arada boşluk veya ayraç yoktur.
2. Hayır. `RegisterRequest` içinde `role` alanı yoktur; Jackson bilinmeyen alanı yok sayar (veya `AuthServiceImpl.register` sabit `Role.USER` atar, `AuthService.java:49`).
3. Parametre çözümleme ve tip dönüşümü Spring MVC tarafından `@PreAuthorize` AOP kontrolünden önce çalıştırılır (`OrderControllerHttpTest.java:206-212`).
4. `fieldErrors` (`Map<String, String>`) alanı dolar (`GlobalExceptionHandler.java:104-115`).
5. Hayır, reddedilir. `@DecimalMin(value = "0.0", inclusive = false)` (`ProductRequest.java:20`) `0.0` değerini de hariç tutar.
