# Modül 09 — Controller'lar, Sayfalama ve Swagger

**Derinlik:** orta. Controller katmanının sorumluluk sınırı, HTTP sözleşmesi, sayfalama güvenliği (`max-page-size` ve sıralama beyaz listesi), `open-in-view=false` etkisi ve OpenAPI/Swagger yapılandırması incelenmiştir.
**Dosyalar:** `controller/AuthController.java`, `NotificationController.java`, `OrderController.java`, `PaymentController.java`, `ProductController.java`, `UserController.java`; `util/PageableValidator.java`; `dto/common/PageResponse.java`; `config/SwaggerConfig.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Controller katmanı bir bankanın **gişe penceresidir**:
- Gişe memuru (Controller) müşterinin formunu alır (`@RequestBody`, `@PathVariable`, `@RequestParam`), eksik alan var mı diye bakar (`@Valid`), kimliğini doğrular (`@AuthenticationPrincipal`), işlemi arka ofise (Service) iletir ve sonucu uygun zarfla (`200 / 201 / 204`) teslim eder.
- **Kural:** Gişede iş kuralı yazılmaz ("stok yeterli mi?", "son admin mi?" gibi kararlar servise aittir).
- **Sayfalama** müşteriye 10.000 kaydı tek seferde değil, 10'arlık (en fazla 50'lik) desteler halinde vermektir.
- **Swagger** ise bankadaki tüm işlemlerin canlı test edilebildiği **interaktif işlem rehberidir** (yalnızca `dev` profilinde açık).

---

## 2. Kavramlar

### 2.1 İnce Controller (Thin Controller) İlkesi
Controller yalnızca HTTP katmanının işlerini yapar: yol eşleme, parametre bağlama, `@Valid`, `@PreAuthorize` ve HTTP durum kodu seçimi. İş mantığı controller'a sızarsa test etmek zorlaşır ve aynı kural başka bir yerden (ör. mesaj kuyruğu, zamanlanmış görev) çağrılamaz. Bu projede 6 controller'ın tamamı ince controller ilkesine uymaktadır.

### 2.2 `@AuthenticationPrincipal`
Spring Security'nin `SecurityContextHolder` içindeki `Authentication.getPrincipal()` nesnesini doğrudan controller metoduna parametre olarak enjekte eder (ör. `OrderController.java:32`). Böylece controller içinde `SecurityContextHolder.getContext()...` gibi kalıp kodlar yazılmaz ve kullanıcının ID'si istek gövdesinden değil, **doğrulanmış JWT oturumundan** alınır.

### 2.3 Sayfalama Güvenliği: `max-page-size` ve Sıralama Beyaz Listesi
- **Üst sınır (`max-page-size=50`, `application.properties:21`):** İstemci `?size=100000` gönderirse Spring bunu otomatik olarak `50`'ye düşürür. Bu sınır olmasaydı tek bir istek tüm tabloyu belleğe çekip uygulamayı kilitleyebilirdi (DoS/OOM).
- **Sıralama beyaz listesi (`PageableValidator`):** İstemci `?sort=password,asc` veya entity'de olmayan `?sort=hacked,desc` gönderdiğinde doğrudan repository'ye giderse ya hassas alana göre sıralama yapılır ya da Spring Data `PropertyReferenceException` (500) atar. `PageableValidator.validateSort` yalnızca izinli alanları kabul eder, gerisine `400 VALIDATION_ERROR` döner.

### 2.4 `PageResponse<T>` vs Spring `Page<T>`
Spring Data'nın `Page<T>` nesnesi doğrudan JSON'a çevrilirse içindeki karmaşık `pageable`/`sort` alt nesneleri dış API sözleşmesine sızar ve Spring sürüm güncellemelerinde yapı değişebilir. `PageResponse<T>` (`dto/common/PageResponse.java:11-33`) yalnızca 7 temiz alan döner: `content`, `page`, `size`, `totalPages`, `totalElements`, `first`, `last`.

### 2.5 `open-in-view=false` (`application.properties:27`)
Spring Boot varsayılan olarak `open-in-view=true` (OSIV) açar; bu da veritabanı bağlantısının tüm HTTP isteği boyunca (JSON serileştirmesi bitene kadar) açık kalmasına neden olur. Bu projede bilinçli olarak kapatılmıştır: tüm veritabanı okumaları ve entity → DTO dönüşümleri servis katmanındaki `@Transactional` içinde biter, controller'a yalnızca DTO ulaşır.

---

## 3. Kod turu

### 3.1 Controller envanteri (özet tablo)

| Controller | Kök yol | Uçlar ve yetki | HTTP kodları |
|---|---|---|---|
| `AuthController` | `/api/auth` | `POST /register`, `/login`, `/refresh`, `/logout`, `/oauth2/exchange` (`permitAll`) | `201`, `200`, `204` |
| `ProductController` | `/api/products` | `GET /get/{id}`, `GET /getAll` (`permitAll`); `POST /create`, `PUT /update/{id}`, `DELETE /delete/{id}` (`ADMIN`) | `201`, `200`, `204` |
| `OrderController` | `/api/orders` | `POST /create`, `PATCH /{id}/cancel`, `GET /get/{id}`, `GET /my` (oturum); `GET /user/{userId}`, `PATCH /{id}/status`, `GET /all` (`ADMIN`) | `201`, `200` |
| `PaymentController` | `/api/payments` | `POST /create`, `GET /order/{orderId}` (oturum; sahiplik/admin serviste) | `201`, `200` |
| `UserController` | `/api/users` | `GET /get/{id}`, `PUT /me/password` (oturum); `POST /create`, `PUT /update/{id}`, `DELETE /delete/{id}`, `GET /get/all` (`ADMIN`) | `201`, `200`, `204` |
| `NotificationController` | `/api/notifications` | `GET /my`, `PATCH /{id}/read`, `GET /my/unread-count` (oturum) | `200`, `204` |

### 3.2 `PageableValidator.java` (`:9-29`)
- `:12-13` `private PageableValidator()` — utility sınıfının `new` ile örneklenmesini engeller.
- `:16-26` `validateSort(Pageable pageable, Set<String> allowedFields)`: `pageable.getSort()` içindeki her sıralama ölçütünün `order.getProperty()` değerini beyaz listede arar; yoksa `BusinessException(ErrorType.VALIDATION_ERROR, "Geçersiz Sıralama...")` fırlatır.
- Kullanıldığı yerler: `OrderServiceImpl` (`id, status, totalPrice, createdAt`), `ProductServiceImpl` (`id, name, price, stockQuantity, createdAt`), `UserServiceImpl` (`id, username, email, role`), `NotificationServiceImpl` (`id, createdAt`).

### 3.3 `SwaggerConfig.java` (`:13-50`)
- `:24-34` OpenAPI meta bilgileri (`title`, `version`, `description`, `contact`, `license`).
- `:37-46` `bearerAuth` güvenlik şeması (`HTTP`, `bearer`, `JWT`): Swagger UI'daki **"Authorize"** butonunu ekler; token bir kez yapıştırıldığında tüm deneme isteklerine `Authorization: Bearer <token>` başlığı otomatik eklenir.
- **Ortam kontrolü:** `application.properties:24-25` Swagger'ı kapatır, `application-dev.properties:4-5` açar; `SecurityConfig.java:43-46` da `/swagger-ui/**` yollarına yalnızca `swaggerEnabled=true` ise izin verir.

---

## 4. Akış (sayfalı liste isteği: `GET /api/orders/my?page=0&size=500&sort=id,asc`)

```text
İstemci: GET /api/orders/my?page=0&size=500&sort=id,asc  (Bearer token)
  │
  ▼
[1] JwtFilter → SecurityContext'e UserPrincipal(id=1) yazar
[2] Spring Data Web (PageableHandlerMethodArgumentResolver):
      size=500 → max-page-size=50 nedeniyle otomatik 50'ye düşürülür!
[3] OrderController.getMyOrders(principal, pageable)
      └─ orderService.getOrdersByUser(1L, pageable)  [@Transactional(readOnly = true)]
           ├─ PageableValidator.validateSort(pageable, ORDER_SORT_FIELDS) → "id" geçerli
           ├─ OrderRepository.findByUserId(1L, pageable)  (@EntityGraph("user"))
           └─ Page.map(orderMapper::toResponse) → PageResponse.from(page)
[4] 200 OK + PageResponse JSON (DB bağlantısı [3] bitince kapanır — open-in-view=false)
```

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| URL adlandırma | Fiil içeren yollar (`/create`, `/get/{id}`, `/getAll`, `/update/{id}`, `/delete/{id}`) | Kaynak odaklı RESTful (`POST /api/products`, `GET /api/products`, `GET /api/products/{id}`, `PUT /api/products/{id}`, `DELETE /api/products/{id}`) | Sektörde kaynak odaklı (isim + HTTP metodu) yaklaşım standarttır; mevcut yapı tutarlı çalıştığı için kırıcı değişiklik yapmadan yeni sürümlerde (v2) tercih edilebilir. |
| Sayfalama | Offset tabanlı (`page` + `size`) | Cursor / keyset tabanlı (`afterId` + `limit`) | Offset tabanlı sayfalama 10.000. sayfada yavaşlar (`OFFSET 100000`); sonsuz kaydırmalı büyük listelerde cursor sayfalama tercih edilir. |
| API Dokümantasyonu | Koddan otomatik OpenAPI (springdoc) | Contract-first OpenAPI (YAML yazıp kod üretme) | Spring Boot projelerinde springdoc ile code-first yaklaşım çok yaygındır. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **Swagger'ın üretimde kapalı olması** (`application.properties:24-25`, `SecurityConfig.java:43-46`) | **İyi uygulama.** Üretimde API uçları ve şema dışarıya açık kalmaz. | — |
| 2 | **`SwaggerConfig.java:37` global `addSecurityItem`** | Tüm uçlara (login/register ve `GET /api/products` dahil) Swagger UI'da kilit simgesi koyar. | İşlevsel sorun yaratmaz; istenirse herkese açık uçlarda `@SecurityRequirements` ile kilit gizlenebilir. |
| 3 | **`PageableValidator.java:20` hata mesajı** | `"Geçersiz Sıralama..."` (`BusinessException` ayraçsız birleştiği için `"Geçersiz veriGeçersiz Sıralama..."` çıkar) ve hangi alanların izinli olduğunu söylemez. | Hata mesajı iyileştirilebilir (Modül 04 açık bulgusuyla birlikte). |

---

## 7. Fazlalıklar / eksikler (öneri)

- **URL tutarlılığı:** `OrderController`'da `/all`, `UserController`'da `/get/all`, `ProductController`'da `/getAll` şeklinde üç farklı liste yolu kullanılmıştır.
- **`@PageableDefault` ile `application.properties` tekrarı:** `default-page-size=10` zaten `application.properties:20`'de tanımlıdır; `@PageableDefault(size = 10, ...)` içindeki `size = 10` zararsız bir tekrardır (asıl önemli olan `sort` ve `direction` kısmıdır).
- **Eksik:** `ProductController`, `UserController`, `PaymentController`, `NotificationController` ve `AuthController` için `@WebMvcTest` HTTP sözleşme testleri henüz yoktur (yalnızca `OrderController` testlidir).

---

## 8. İlgili testler

| Test | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|
| `OrderControllerHttpTest` (`:254-321`) | `@PageableDefault` varsayılanlarını (`page=0, size=10, createdAt DESC`); özel `page/size/sort` parametrelerinin servise doğru iletildiğini; `?size=500` gönderilince `max-page-size=50` sınırına düşürüldüğünü (`:293-301`); `PageResponse` JSON alanlarını (`content`, `totalElements`, `first`, `last`). | `PageableValidator` ile geçersiz sort alanının `400` döndüğünü (`OrderService` mock'lu olduğu için servis içindeki validator çalışmaz). |

---

## 9. Mülakat soruları

1. **RESTful API tasarımında neden `/api/products/delete/5` yerine `DELETE /api/products/5` tercih edilir?**
   REST'te URL kaynağı (isim), HTTP metodu (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`) ise eylemi (fiil) ifade eder. Bu sayede API öngörülebilir, standart ve HTTP önbellekleme kurallarıyla uyumlu olur.
2. **`max-page-size` ayarı neden güvenlik açısından önemlidir?**
   İstemcinin `?size=1000000` gibi aşırı büyük sayfa boyutları isteyerek veritabanını ve JVM belleğini tüketmesini (DoS / OutOfMemoryError) engeller.
3. **`Pageable` sıralama parametrelerinde neden beyaz liste (`PageableValidator`) gerekir?**
   İstemcinin var olmayan alanlarla 500 hatası tetiklemesini veya hassas/indekssiz alanlara göre pahalı sıralama yaptırmasını engellemek için.
4. **`spring.jpa.open-in-view=false` ayarı neyi değiştirir?**
   Hibernate Session'ının controller ve JSON serileştirme aşamasında açık kalmasını engeller; DB bağlantısı servis transaction'ı bitince havuza iade edilir ve yanlışlıkla controller'da LAZY sorgu atılması `LazyInitializationException` ile erken yakalanır.
5. **Springdoc'ta `Pageable` parametresine `@ParameterObject` yazılmazsa Swagger UI'da ne görünür?**
   Ayrı `page`, `size`, `sort` sorgu kutuları yerine tek bir karmaşık `pageable` JSON nesnesi alanı görünür ve kullanımı zorlaşır.

---

## 10. Kendini sına

1. İstemci `GET /api/orders/my?size=500` isteği attığında `OrderServiceImpl.getOrdersByUser` metoduna ulaşan `pageable.getPageSize()` değeri kaç olur? Bu sınırı hangi ayar belirler?
2. İstemci `GET /api/orders/my?sort=password,asc` gönderirse hangi sınıf, hangi HTTP durum koduyla engeller?
3. `UserController.changePassword` (`PUT /api/users/me/password`, `:75-82`) neden kullanıcı ID'sini URL yolundan (`/users/{id}/password`) değil `@AuthenticationPrincipal UserPrincipal`'dan almaktadır?
4. `ProductController` içinde `GET /api/products/getAll` ucunda neden `@PreAuthorize` yoktur ama `POST /api/products/create` ucunda vardır?
5. `SwaggerConfig` dev profilinde açıkken üretimde (profilsiz) kapalı olmasını hangi iki yapılandırma birlikte sağlar?

---

## 11. Alıştırma

**Kağıt-kalem incelemesi:**
`OrderController`, `ProductController` ve `UserController`'daki tüm uçları bir tablo halinde yan yana yazın ve her birini kaynak odaklı RESTful karşılığına çevirin (ör. `POST /api/orders/create` → `POST /api/orders`, `PATCH /api/orders/{id}/cancel` → aynı kalır veya alt kaynak). Hangi uçlarda `PUT` ile `PATCH` arasındaki farkın doğru kullanıldığını not edin.

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Controller katmanının sınırları nelerdir, sayfalama uçları kötü niyetli veya hatalı parametrelere karşı hangi iki mekanizmayla korunur ve Swagger üretimde nasıl kapalı tutulur?"*

---

## Cevaplar

1. `50` olur. `application.properties:21` içindeki `spring.data.web.pageable.max-page-size=50` ayarı bunu zorlar (`OrderControllerHttpTest.java:293-301`).
2. `PageableValidator.validateSort` (`PageableValidator.java:16-26`) `"password"` alanını `ORDER_SORT_FIELDS` beyaz listesinde bulamaz ve `BusinessException(ErrorType.VALIDATION_ERROR)` (`400 Bad Request`) fırlatır.
3. Kullanıcının yalnızca kendi şifresini değiştirebilmesi için; kimlik bilgisi URL'den değil, doğrulanmış JWT oturumundan (`principal.getId()`) alınır (IDOR/yetki aşımı riskini ortadan kaldırır).
4. Ürün görüntüleme/listeleme herkese (anonim ziyaretçilere de) açıktır (`SecurityConfig.java:49`); ürün ekleme/güncelleme/silme ise yalnızca `ADMIN` yetkisi gerektirir (`ProductController.java:26,45,51` ve `SecurityConfig.java:50`).
5. `application.properties:24-25` (`springdoc.swagger-ui.enabled=false`, `api-docs.enabled=false`) + `SecurityConfig.java:43-46` (`if (swaggerEnabled)` kontrolü). `application-dev.properties:4-5` bunları yalnızca `dev` profilinde `true` yapar.
