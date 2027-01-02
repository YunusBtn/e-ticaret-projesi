# 🛒 E-Ticaret Backend

[![CI](https://github.com/YunusBtn/e-ticaret-projesi/actions/workflows/ci.yml/badge.svg)](https://github.com/YunusBtn/e-ticaret-projesi/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-brightgreen)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-blue)
![Redis](https://img.shields.io/badge/Redis-8-red)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ-4.4-ff6600)
![Kafka](https://img.shields.io/badge/Kafka-4.4-black)

Spring Boot ile geliştirilmiş, JWT ve Google ile giriş destekleyen e-ticaret REST API'si. Kullanıcı, ürün, sipariş, ödeme ve bildirim yönetimini kapsar. Bildirim ve e-postalar RabbitMQ üzerinden gönderilir, sipariş olayları Kafka'da saklanır. Bütün sistem Docker Compose ile tek komutla ayağa kalkar.

Projenin odağı yalnızca CRUD değil, gerçek sistemlerde karşılaşılan sorunlar: eşzamanlı siparişler, çift istek, çalınmış token, yavaş sorgu, önbellek kesintisi ve kaybolan mesaj.

> **Durum:** Katmanlı monolith ve olay tabanlı iletişim tamamlandı. Sırada mikroservislere geçiş var.
>
> Bu bir eğitim projesidir. Kodda geçen `trendyol` adı yalnızca proje klasörünün adıdır; Trendyol şirketiyle bir bağlantısı yoktur.

## İçindekiler

- [Öne çıkanlar](#öne-çıkanlar)
- [Teknolojiler](#teknolojiler)
- [Mimari](#mimari)
- [Olay tabanlı iletişim](#olay-tabanlı-iletişim)
- [Hızlı başlangıç](#hızlı-başlangıç)
- [API](#api)
- [Güvenlik](#güvenlik)
- [Tasarım kararları](#tasarım-kararları)
- [Testler ve CI](#testler-ve-ci)
- [Karşılaşılan sorunlar](#karşılaşılan-sorunlar)
- [Proje yapısı](#proje-yapısı)
- [Yol haritası](#yol-haritası)

## Öne çıkanlar

**🔐 Kimlik ve güvenlik**
- 15 dakikalık JWT access token, her kullanımda yenilenen refresh token
- Kullanılmış refresh token tekrar gelirse o oturum zincirinin tamamı iptal edilir
- Google ile giriş (OAuth2 / OpenID Connect)
- 5 hatalı girişte 15 dakika kilit, `/api/auth/*` için IP başına istek sınırı

**📦 Sipariş ve stok**
- Stok düşürme, kalemler ve toplam tutar tek transaction'da
- `Idempotency-Key` ile aynı isteğin ikinci sipariş açması önlenir
- Optimistic locking ile stok tutarlılığı, sabit kilit sırası ile deadlock önlemi
- 30 dakika ödenmeyen sipariş otomatik iptal edilir, stok iade edilir

**📨 Olay tabanlı iletişim**
- Transactional outbox: sipariş ile mesajı aynı transaction'da kaydedilir, mesaj kaybolmaz
- RabbitMQ ile bildirim ve e-posta; her işin kendi kuyruğu ve kendi dead letter kuyruğu
- Kafka ile saklanan ve baştan okunabilen sipariş olayları
- Tekrar gelen mesaja dayanıklı consumer'lar, artan aralıklarla yeniden deneme
- RabbitMQ, Kafka ya da e-posta sunucusu kapalıyken de sipariş alınır

**⚡ Performans**
- Sorgulara göre tasarlanmış composite ve partial index'ler
- N+1 önlemi; sipariş listesinin sorgu sayısı testle sabitlenmiştir
- Ürün detayı için Redis önbelleği; Redis kapalıyken okuma PostgreSQL'den devam eder

**🛠️ Altyapı**
- Flyway ile sürümlenmiş şema
- Çok aşamalı Dockerfile, root olmayan kullanıcı
- GitHub Actions ile test ve image derleme, Testcontainers ile gerçek PostgreSQL, Redis, RabbitMQ ve Kafka üzerinde testler

## Teknolojiler

| Alan | Kullanılanlar |
|---|---|
| Dil / çatı | Java 21, Spring Boot 4.2 |
| Veri | PostgreSQL 18, Spring Data JPA, Hibernate, Flyway |
| Önbellek | Redis 8, Spring Cache |
| Mesajlaşma | RabbitMQ 4.4, Apache Kafka 4.4, Spring AMQP, Spring for Apache Kafka |
| E-posta | Spring Mail, Thymeleaf, Mailpit (geliştirme) |
| Güvenlik | Spring Security, JWT, OAuth2 / OIDC (Google), BCrypt |
| Test | JUnit 6, Mockito, AssertJ, MockMvc, Awaitility, Testcontainers |
| Altyapı | Docker, Docker Compose, GitHub Actions, GHCR |
| Diğer | ShedLock, MapStruct, Bean Validation, springdoc (Swagger UI), Lombok |

## Mimari

```mermaid
flowchart TD
    A[İstemci] --> B[Rate limit ve JWT filtreleri]
    B --> C[Controller]
    C --> D[Service]
    J[Zamanlanmış işler] --> D
    D --> E[Repository]
    D --> F[(Redis)]
    E --> G[(PostgreSQL)]
    G --> O[Outbox relay]
    O --> R[RabbitMQ]
    O --> K[Kafka]
    R --> N[Bildirim ve e-posta]
```

Her katmanın tek sorumluluğu vardır: Controller isteği karşılar, Service iş kurallarını ve transaction'ı yönetir, Repository veriye erişir. API'den entity dönmez, veri DTO'larla taşınır.

**Temel ilke:** PostgreSQL doğruluğun kaynağıdır. Redis kaybolabilir bir yardımcıdır; mesajlar da önce PostgreSQL'e yazılır, sonra gönderilir.

### Veri modeli

```mermaid
erDiagram
    USER ||--o{ ORDER : verir
    USER ||--o{ NOTIFICATION : alir
    USER ||--o{ REFRESH_TOKEN : sahiptir
    USER ||--o{ USER_IDENTITY : baglar
    USER ||--o{ IDEMPOTENCY_KEY : gonderir
    ORDER ||--|{ ORDER_ITEM : icerir
    PRODUCT ||--o{ ORDER_ITEM : satilir
    ORDER ||--o| PAYMENT : odenir
    ORDER |o--o| IDEMPOTENCY_KEY : eslesir
```

### Sipariş durumları

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> PAID : ödeme
    PENDING --> CANCELLED : müşteri iptali veya 30 dk zaman aşımı
    PAID --> SHIPPED
    SHIPPED --> DELIVERED
```

## Olay tabanlı iletişim

Sipariş oluşturulduğunda, ödendiğinde, kargoya verildiğinde, teslim edildiğinde ve iptal edildiğinde bir olay üretilir.

```mermaid
flowchart LR
    S[Sipariş işlemi] -->|aynı transaction| O[(outbox_events)]
    O --> RR[OutboxRelay] --> X{{trendyol.orders}}
    X --> Q1[trendyol.notifications] --> C1[Bildirim]
    X --> Q2[trendyol.emails] --> C2[E-posta]
    Q1 -. işlenemezse .-> D1[trendyol.notifications.dlq]
    Q2 -. işlenemezse .-> D2[trendyol.emails.dlq]
    O --> KR[KafkaOutboxRelay] --> T[[trendyol.order-events]] --> C3[Olay geçmişi]
    T -. işlenemezse .-> D3[[trendyol.order-events-dlt]]
```

| Soru | Çözüm |
|---|---|
| Sipariş kaydedildi, mesaj gitmeden uygulama çöktü | Mesaj `outbox_events` tablosunda bekler, uygulama açılınca gönderilir |
| Aynı mesaj iki kez geldi | `processed_messages` tablosu sayesinde ikinci kez işlenmez |
| Consumer hata aldı | RabbitMQ'da 10 saniyeden başlayan aralıklarla 5, Kafka'da 1, 2 ve 4 saniye arayla 3 kez yeniden denenir |
| Hiçbir denemede işlenemedi | Mesaj dead letter kuyruğuna veya topic'ine gider, `ERROR` log'u yazılır |
| E-posta sunucusu kapalı | Bildirimler etkilenmez, e-postanın kendi kuyruğu vardır |
| RabbitMQ kapalı | Sipariş alınır, mesajlar tabloda birikir. Kafka'ya gönderim etkilenmez |

**Neden ikisi birden?** RabbitMQ iş dağıtır: bildirim yaz, e-posta gönder. Mesaj işlenince silinir. Kafka olayı saklar: sonradan eklenen bir servis geçmişi okuyabilir. Bu boyutta bir projede tek biri yeterli olurdu; ikisi, farklarını uygulamada göstermek için birlikte kullanılmıştır.

**Bilinen sınır:** Teslimat *at-least-once* çalışır. E-posta gönderildikten sonra, işlem kaydedilmeden önce uygulama çökerse aynı e-posta ikinci kez gidebilir. Kaybolması yerine nadir tekrar tercih edilmiştir.

## Hızlı başlangıç

**Gereksinim:** Docker ve Docker Compose

```bash
git clone https://github.com/YunusBtn/e-ticaret-projesi.git
cd e-ticaret-projesi/trendyol
cp .env.example .env
```

`.env` dosyasını aç ve örnek değerleri kendi değerlerinle değiştir. `JWT_SECRET` için:

```bash
openssl rand -base64 32
```

Sonra başlat:

```bash
docker compose up --build
```

| Adres | Ne var? |
|---|---|
| http://localhost:8080/swagger-ui/index.html | Swagger arayüzü |
| http://localhost:8025 | Mailpit: uygulamanın gönderdiği e-postalar. Hiçbiri dışarı gitmez |
| http://localhost:15672 | RabbitMQ yönetim paneli. Giriş bilgileri `.env` dosyasındaki `RABBITMQ_...` değerleri |

### Ortam değişkenleri

Compose ile çalıştırırken zorunlu bir değer eksikse uygulama başlamaz.

| Değişken | Açıklama | Zorunlu |
|---|---|:---:|
| `DB_USERNAME`, `DB_PASSWORD` | Veritabanı bilgileri | ✅ |
| `REDIS_PASSWORD` | Redis şifresi | ✅ |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | RabbitMQ bilgileri | ✅ |
| `JWT_SECRET` | Base64 kodlu, en az 256 bit | ✅ |
| `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` | İlk açılışta oluşturulan yönetici hesabı | ✅ |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google ile giriş. Kullanmayacaksan örnek değerler kalabilir | ✅ |
| `OAUTH2_REDIRECT_URI` | Google girişi sonrası yönlendirilecek istemci adresi | |
| `JWT_EXPIRATION` | Access token ömrü, ms (varsayılan 15 dakika) | |
| `JWT_REFRESH_EXPIRATION` | Refresh token ömrü, ms (varsayılan 7 gün) | |
| `SPRING_PROFILES_ACTIVE` | Varsayılan `dev` | |

### İlk giriş

1. Swagger'da `POST /api/auth/login` ile `.env`'deki yönetici bilgileriyle giriş yap.
2. Cevaptaki `token` değerini sağ üstteki **Authorize** butonuna, başına `Bearer` yazmadan yapıştır.

`dev` profilinde 50 kullanıcı, 40 ürün ve 200 siparişlik demo verisi ilk açılışta otomatik üretilir. Demo kullanıcılarının şifresi `Test1234!`. Demo verisi ve Swagger yalnızca bu profilde açıktır.

### Olayları izlemek

Bir sipariş verip iptal et. İptal e-postası Mailpit'e düşer, uygulama log'unda `Kafka'dan okundu` satırları görünür. Kafka'daki olayları doğrudan okumak için:

```bash
docker exec trendyol-kafka sh -c "cd /opt/kafka/bin && ./kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic trendyol.order-events --from-beginning --timeout-ms 5000"
```

## API

Tüm endpoint'ler Swagger'da denenebilir. Başlıcaları:

Adres kaydı, HTTP metodu eylemi söyler: `GET` okur, `POST` oluşturur, `PUT` günceller, `DELETE` siler.

| Alan | Endpoint | Erişim |
|---|---|---|
| Kayıt, giriş | `POST /api/auth/register`, `/login` | Herkes |
| Oturum yenileme, çıkış | `POST /api/auth/refresh`, `/logout` | Refresh token sahibi |
| Google ile giriş | `GET /oauth2/authorization/google` | Herkes |
| Ürün listeleme | `GET /api/products`, `GET /api/products/{id}` | Herkes |
| Ürün yönetimi | `POST /api/products`, `PUT` ve `DELETE /api/products/{id}` | ADMIN |
| Sipariş verme | `POST /api/orders` | Giriş yapmış |
| Siparişlerim | `GET /api/orders/my` | Giriş yapmış |
| Sipariş detayı | `GET /api/orders/{id}` | Sahibi veya ADMIN |
| Sipariş iptali | `PATCH /api/orders/{id}/cancel` | Sahibi |
| Bütün siparişler | `GET /api/orders` | ADMIN |
| Sipariş durumu | `PATCH /api/orders/{id}/status` | ADMIN |
| Ödeme | `POST /api/payments` | Sipariş sahibi |
| Bildirimlerim | `GET /api/notifications/my` | Giriş yapmış |
| Şifre değiştirme | `PUT /api/users/me/password` | Giriş yapmış |
| Kullanıcı yönetimi | `GET` ve `POST /api/users`, `PUT` ve `DELETE /api/users/{id}` | ADMIN |

> Ödeme sağlayıcısı simüle edilmiştir, gerçek para hareketi yoktur.

### Sipariş örneği

```http
POST /api/orders
Authorization: Bearer <token>
Idempotency-Key: 8e03978e-40d5-43e8-bc93-6894a57f9324
Content-Type: application/json

{
  "items": [
    { "productId": 1, "quantity": 2 }
  ]
}
```

Kullanıcı kimliği gövdede gönderilmez, token'dan alınır. `Idempotency-Key` isteğe bağlıdır:

| İstek | Sonuç |
|---|---|
| Yeni anahtar | Sipariş oluşur |
| Aynı anahtar, aynı içerik | Yeni sipariş açılmaz, ilk sipariş döner |
| Aynı anahtar, farklı içerik | `422` |

### Sayfalama ve sıralama

```http
GET /api/products?name=asus&page=0&size=5&sort=price,desc
```

```json
{
  "content": [],
  "page": 0,
  "size": 5,
  "totalPages": 8,
  "totalElements": 40,
  "first": true,
  "last": false
}
```

`size` en fazla 50'dir. Yalnızca izin verilen alanlarda sıralama yapılabilir, aksi hâlde `400` döner.

### Hata formatı

Tüm hatalar aynı biçimde döner:

```json
{
  "timestamp": "2026-12-19T16:05:12",
  "status": 409,
  "error": "Conflict",
  "message": "Kayıt başka bir işlem tarafından değiştirildi, lütfen tekrar deneyin",
  "path": "/api/orders"
}
```

Doğrulama hatalarında ayrıca alan bazlı `fieldErrors` bulunur.

| Kod | Anlamı |
|---|---|
| `400` | Doğrulama hatası, okunamayan istek |
| `401` / `403` | Kimlik doğrulanamadı / yetki yok |
| `404` | Kayıt yok ya da sana ait değil |
| `409` | Çakışma: stok yetersiz, eşzamanlı güncelleme, geçersiz durum geçişi |
| `422` | `Idempotency-Key` farklı içerikle tekrar kullanılmış |
| `429` | Çok fazla istek |
| `503` | Geçici olarak kullanılamayan servis |

## Güvenlik

- **Sahiplik kontrolü:** Kimlik her zaman token'dan okunur. Başkasına ait sipariş için de "bulunamadı" döner, böylece hangi kayıtların var olduğu sızmaz (IDOR önlemi).
- **Refresh token:** Veritabanında yalnızca SHA-256 özeti saklanır. Her yenilemede yeni token üretilir, eskisinin tekrar kullanımı hırsızlık sayılır ve bütün aile iptal edilir.
- **Şifreler:** BCrypt ile saklanır. Giriş hatası tek tiptir, kayıtlı kullanıcı adları keşfedilemez.
- **Deneme sınırları:** Giriş denemeleri ve istek sayıları Redis'te tutulur, Lua betikleriyle atomik artırılır.
- **Rol değişikliği anında geçerlidir:** Rol JWT'ye yazılmaz, her istekte veritabanından okunur.
- **Şifre değiştirme:** Mevcut şifre sorulur ve bütün oturumlar kapatılır. Google ile açılmış, şifresi olmayan hesapta istek reddedilir; ele geçirilen bir oturum kalıcı erişime dönüşemez.
- **Mesajlarda kişisel veri yok:** Olaylar yalnızca numara ve tutar taşır. E-posta adresi gönderim anında veritabanından okunur.
- **Sırlar:** Koda değil ortam değişkenine yazılır.

## Tasarım kararları

| Karar | Neden? |
|---|---|
| Flyway, `ddl-auto=update` değil | Şema değişiklikleri sürüm kontrolünde ve tekrarlanabilir olur |
| `unit_price` sipariş anında kopyalanır | Ürün fiyatı değişse de geçmiş siparişler değişmez |
| Stokta optimistic locking | Aynı son ürünü iki kişi aynı anda alamaz |
| Ürünler id sırasıyla kilitlenir | Ters sıralı iki sipariş birbirini kilitlemez |
| Idempotency anahtarı PostgreSQL'de | Anahtar ve sipariş aynı transaction'da kaydolur ya da birlikte geri alınır |
| Her zaman aşımı iptali ayrı transaction | Bir siparişteki hata diğerlerini etkilemez |
| Önbellek commit'ten sonra silinir | Geri alınan bir işlem önbelleği etkilemez |
| Giriş kilidi ve rate limit fail-open | Redis kesintisi kullanıcıların girişini engellemez |
| Her foreign key'e index eklenmez | Kullanan sorgusu olmayan index yalnızca yazmayı yavaşlatır |
| Transactional outbox | Veritabanı ve mesaj sunucusu aynı transaction'a giremez; doğrudan gönderim mesaj kaybettirirdi |
| Bildirim ve e-posta için ayrı kuyruk | Birindeki hata diğerini durdurmaz |
| Kafka'da key sipariş numarası | Sıra yalnızca aynı partition içinde korunur |
| RabbitMQ relay'i `SKIP LOCKED`, Kafka relay'i ShedLock kullanır | Birinde işi bölüşmek, diğerinde sırayı korumak önemli |
| Kafka'da tekrar deneme kısa tutulur | Beklerken aynı partition'daki diğer olaylar da bekler |
| Tek `BusinessException` ve `ErrorType` kataloğu | Hata türleri ve HTTP kodları tek yerden yönetilir |

## Testler ve CI

Entegrasyon testleri gerçek PostgreSQL, Redis, RabbitMQ, Kafka ve Mailpit container'ları açar, bu yüzden Docker'ın çalışıyor olması gerekir:

```bash
cd trendyol
./mvnw verify
```

360'tan fazla test vardır. Öne çıkanlar:

- **Eşzamanlılık:** ters sıralı siparişler, aynı anahtarla aynı anda gelen iki istek, aynı refresh token ile paralel yenileme
- **Sorgu sayısı:** sipariş listesinin N+1 üretmediği sayılarak doğrulanır
- **Dayanıklılık:** Redis kapalıyken uygulamanın davranışı
- **Mesajlaşma:** çift gelen mesaj, kapalı e-posta sunucusu, bozuk mesajın dead letter'a gitmesi, Kafka'da olay sırası
- **Zaman:** `Clock` ile beklemeden sipariş zaman aşımı
- **HTTP ve yetki:** durum kodları, doğrulama ve rol kuralları

Her pull request'te testler koşar ve Docker image derlenir. `main`'e birleşen sürümün image'ı GitHub Container Registry'ye gönderilir.

## Karşılaşılan sorunlar

Geliştirme sırasında gerçekten yaşanan ve çözülen sorunlardan bazıları:

- **İki entity aynı tabloya bağlandı.** `OrderItem` yanlışlıkla `orders` tablosunu gösteriyordu. Hibernate hata vermedi, alanlar tek tabloda birleşti. *Ders: şemayı migration ile yönet.*
- **`ddl-auto=update` eski kolonu silmedi.** Entity'den çıkarılan kolon `NOT NULL` kaldı ve her sipariş kaydı hata verdi. Flyway'e bu yüzden geçildi.
- **Sipariş sahibi istekten okunuyordu.** Giriş yapan herkes başkası adına sipariş verebilirdi. Kimlik artık token'dan alınıyor.
- **Log'daki hata nedeni kayboluyordu.** Log mesajında `{}` yer tutucusu unutulmuştu. *Ders: log satırları da gözden geçirilmeli.*
- **Unutulan anotasyon derleme hatası vermez.** `@Scheduled` olmadan iş hiç çalışmaz ama testler yeşil kalabilir. Artık gece çalışan temizlik işlerinin zamanlandığı da test ediliyor.
- **Testler yerelde geçti, CI'da kırıldı.** Spring, test ortamını duraklatıp yeniden başlatınca kapalı olması gereken RabbitMQ dinleyicisi de açılıyor ve testin mesajını alıyordu. *Ders: testin arka planda neyi başlattığını bil.*
- **`if (x != null)` bir güvenlik açığını gizledi.** Şifresi olmayan Google hesabında mevcut şifre kontrolü tamamen atlanıyordu. *Ders: "null ise ne oluyor?" sorusu da test edilmeli.*

## Proje yapısı

```text
trendyol/
├── src/main/java/com/yunus
│   ├── config/        Security, önbellek, zamanlama, filtreler
│   ├── consumer/      RabbitMQ ve Kafka dinleyicileri
│   ├── controller/    REST uç noktaları
│   ├── dto/           İstek ve cevap nesneleri
│   ├── entity/        JPA entity'leri
│   ├── enums/         Sipariş durumları, roller
│   ├── event/         Sipariş olayları
│   ├── exception/     ErrorType, BusinessException, GlobalExceptionHandler
│   ├── job/           Zamanlanmış işler
│   ├── mapper/        MapStruct arayüzleri
│   ├── model/         UserPrincipal
│   ├── outbox/        Mesajları tablodan RabbitMQ ve Kafka'ya taşıyanlar
│   ├── repository/    Spring Data JPA
│   ├── service/       İş kuralları
│   └── util/          Yardımcı sınıflar
├── src/main/resources
│   ├── db/migration/  Flyway migration'ları
│   ├── redis/         Lua betikleri
│   └── templates/     E-posta şablonları
├── docs/egitim/       Türkçe eğitim notları
├── compose.yaml
└── Dockerfile
```

## Yol haritası

- [x] Katmanlı monolith, JWT, rol ve sahiplik kontrolü
- [x] Refresh token, giriş denemesi sınırı, Google ile giriş
- [x] Testcontainers ile entegrasyon testleri, GitHub Actions
- [x] Redis: önbellek, rate limiting
- [x] Veritabanı performansı: index'ler, N+1, deadlock önlemi
- [x] Zamanlanmış işler ve idempotency
- [x] RabbitMQ ve Kafka ile olay tabanlı iletişim, bildirim ve e-posta
- [ ] Mikroservisler: servis ayırma, API Gateway, Keycloak, Resilience4j
- [ ] Gözlemlenebilirlik: Prometheus, Grafana, dağıtık izleme
- [ ] Canlıya alma: AWS ve Kubernetes temelleri

## Lisans

MIT

---

**Yunus Emre Bütün** · Yazılım Mühendisliği · [GitHub](https://github.com/YunusBtn) · [LinkedIn](https://www.linkedin.com/in/yunus-emre-butun/) · [YouTube](https://www.youtube.com/@YunusEmreBtn)
