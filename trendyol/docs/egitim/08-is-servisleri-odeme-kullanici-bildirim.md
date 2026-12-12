# Modül 08 — İş Servisleri II: Ödeme, Kullanıcı ve Bildirim

**Derinlik:** yüksek (satır satır). Ödeme doğrulama sırası, `DataIntegrityViolationException` kısıt ayrımı (tasarım notu), soft delete + anonimleştirme, son yönetici koruması (`FOR UPDATE`), şifre değiştirme ve bildirim sahipliği ayrıntılı olarak incelenmiştir.
**Dosyalar:** `service/PaymentService.java`, `service/PaymentServiceImpl.java`, `service/UserService.java`, `service/UserServiceImpl.java`, `service/NotificationService.java`, `service/NotificationServiceImpl.java`, `util/EmailNormalizer.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:**
- **`PaymentServiceImpl`** kasa görevlisidir: önce "bu sipariş senin mi?" diye sorar, sonra "daha önce ödendi mi?", "durumu uygun mu?" ve "tutar kuruşu kuruşuna tutuyor mu?" kontrollerini sırayla yapar; en son fişi keser ve siparişi `PAID` yapar.
- **`UserServiceImpl`** insan kaynakları / hesap yöneticisidir: kullanıcı silinirken geçmiş siparişleri bozmamak için kaydı fiziksel silmez, kişisel verileri kazıyıp (anonimleştirip) devre dışı bırakır; sistemin son yöneticisinin kazara silinmesini engeller.
- **`NotificationServiceImpl`** posta kutusudur: her kullanıcı yalnızca kendi bildirimlerini görebilir ve okundu işaretleyebilir.

---

## 2. Kavramlar

### 2.1 Ödeme Kontrol Sırası Neden Önemlidir?
`PaymentServiceImpl.createPayment` kontrolleri rastgele değil, **güvenlik ve bilgi sızdırmama** sırasıyla yapar:
1. **Sahiplik (`getOrderEntityForOwner`):** Önce siparişin bu kullanıcıya ait olduğu doğrulanır. Aksi halde başka bir kullanıcının *ödenmiş* siparişini ödemeye çalışan saldırgan `409 DUPLICATE_ENTRY` alarak "bu ID'li sipariş var ve ödenmiş" bilgisini öğrenirdi (`PaymentServiceImplTest.java:156-171`).
2. **Çift ödeme kontrolü (`findByOrderId`):** Siparişin ödemesi zaten varsa `409 DUPLICATE_ENTRY`.
3. **Sipariş durumu (`PENDING`):** İptal edilmiş veya zaten ödenmiş sipariş ödenemez (`400 INVALID_PAYMENT`).
4. **Tutar karşılaştırması (`BigDecimal.compareTo`):** `equals` DEĞİL `compareTo == 0` kullanılır! Çünkü Java'da `new BigDecimal("100.0").equals(new BigDecimal("100.00"))` **`false`** döner (ölçek/scale farkı), oysa `compareTo` sayısal değerleri karşılaştırıp `0` döner (`PaymentServiceImplTest.java:145-153`).

### 2.2 Tasarım Notu: `DataIntegrityViolationException` ve Kısıt Ayrımı
İki eşzamanlı ödeme isteği aynı anda `findByOrderId` kontrolünü geçip `paymentRepository.save(payment)` çağırabilir (race condition). Veritabanındaki `UNIQUE (order_id)` kısıtı (`payments_order_id_key`, `V1:58`) ikinci `INSERT`'i reddeder ve Spring `DataIntegrityViolationException` fırlatır.

**Sık yapılan tasarım hatası (kör catch):**
Eğer `catch (DataIntegrityViolationException e)` bloğu **hiç ayrım yapmadan** her kısıt ihlalini `409 DUPLICATE_ENTRY ("Bu siparişe ait ödeme zaten var")` olarak çevirseydi ne olurdu?
- `save()` sırasında başka kısıtlar da ihlal edilebilir:
  - `payments_method_check` / `payments_status_check` (`CHECK` kısıtı — ör. enum ile DB kısıtı uyumsuzsa)
  - `fk_payments_order` (`FOREIGN KEY` ihlali)
  - `NOT NULL` ihlali (ör. bir alan yanlışlıkla boş kaldıysa)
  - `NUMERIC` taşması veya sütun uzunluğu aşımı
- Bu durumda gerçekte bir **yazılım/şema hatası** (500 olması gereken bir durum) varken kullanıcıya yanlışlıkla **"Bu siparişe ait ödeme zaten var"** denirdi; hem kullanıcı yanılır hem hata loglarda gizlenirdi.

**Sektörde yaygın çözüm ve bu projedeki mevcut durum:**
- Sektörde `DataIntegrityViolationException`'ın sebep zincirinde Hibernate'in `ConstraintViolationException.getConstraintName()` metodu (veya PostgreSQL SQLState `23505` + kısıt adı) kontrol edilir; yalnızca beklenen UNIQUE kısıtı eşleşirse `409` üretilir, diğer tüm kısıt ihlalleri olduğu gibi yeniden fırlatılır (`throw e;` → 500 `INTERNAL_ERROR` + `log.error`).
- **Mevcut kodda bu çözüm uygulanmıştır** (`PaymentServiceImpl.java:25, 65-71, 88-97`): `isOrderIdUniqueViolation(e)` önce `ConstraintViolationException.getConstraintName()` ile `payments_order_id_key` eşleşmesine bakar, yoksa `getMostSpecificCause().getMessage()` içinde kısıt adını arar. Eşleşmezse `throw e;` ile hatayı aynen iletir (`PaymentServiceImplTest.java:229-243` bu davranışı doğrudan test etmektedir).
- **İnce JPA notu (`save` vs `saveAndFlush`):** `Payment.id` `IDENTITY` olduğu için `INSERT` `save()` anında hemen çalışır ve ihlal `try` bloğunun içinde yakalanır. ID stratejisi ileride `SEQUENCE` olarak değiştirilirse `save()` hemen SQL göndermez; ihlal transaction commit'inde (yani `try-catch` dışında) patlar. Bu yüzden `saveAndFlush` kullanmak strateji değişikliğine karşı daha dayanıklıdır.

### 2.3 Soft Delete + Anonimleştirme ve Son Yönetici Koruması
- **Neden sadece `deletedAt` yetmez?** `users.username` ve `users.email` üzerinde `UNIQUE` kısıtı vardır. Hesabını silen bir kullanıcı (veya başka biri) gelecekte aynı e-posta/kullanıcı adıyla yeniden kayıt olabilmeli ve kişisel veriler (KVKK/GDPR) temizlenmelidir. Bu yüzden `deleted-<uuid>` ve `deleted-<uuid>@deleted.invalid` ile anonimleştirilir.
- **Son yönetici koruması:** Sistemde en az bir `ADMIN` kalmalıdır. İki admin aynı anda birbirini silmeye kalkarsa yarış oluşmaması için `findAllByRoleForUpdate(Role.ADMIN)` (`PESSIMISTIC_WRITE` — `SELECT ... FOR UPDATE`) tüm admin satırlarını kilitler (`UserServiceImpl.java:183`).

### 2.4 `Locale.ROOT` ile E-posta Normalizasyonu
Türkçe yerel ayarında (`tr_TR`) `"ADMIN@EXAMPLE.COM".toLowerCase()` çağrısı büyük `I` harfini noktasız `ı` (`admın@...`) yapar! `EmailNormalizer.java:16-17` `email.trim().toLowerCase(Locale.ROOT)` kullanarak bu klasik Türkçe locale hatasını önler.

---

## 3. Kod turu (satır satır)

### 3.1 `PaymentServiceImpl.java`

| Satır | Kod | Ne yapıyor, neden böyle |
|---|---|---|
| `:25` | `ORDER_ID_UNIQUE_CONSTRAINT = "payments_order_id_key"` | `V1__baslangic_semasi.sql:58` ile aynı kısıt adı. |
| `:35` | `orderService.getOrderEntityForOwner(orderId, principal)` | **1. kontrol (sahiplik):** Yalnızca gerçek sahip ödeyebilir; yabancı veya admin 404 alır. |
| `:37-39` | `paymentRepository.findByOrderId(...).ifPresent(...)` | **2. kontrol (çift ödeme):** Zaten ödenmişse `409 DUPLICATE_ENTRY`. |
| `:42-44` | `if (order.getStatus() != OrderStatus.PENDING)` | **3. kontrol (durum):** İptal edilmiş vb. sipariş ödenemez (`400 INVALID_PAYMENT`). |
| `:47-51` | `if (order.getTotalPrice().compareTo(paymentRequest.getAmount()) != 0)` | **4. kontrol (tutar):** `compareTo` ile ölçek bağımsız eşitlik kontrolü. |
| `:52-58` | `Payment.builder()...status(PaymentStatus.SUCCESS).paidAt(LocalDateTime.now()).build()` | Ödeme nesnesi oluşturulur (gerçek ödeme ağ geçidi olmadığı için doğrudan `SUCCESS`). |
| `:63-71` | `try { savedPayment = paymentRepository.save(payment); } catch (DataIntegrityViolationException e)` | Yarış durumunda `payments_order_id_key` ihlalini `409 DUPLICATE_ENTRY`'ye çevirir; başka kısıt ihlaliyse `:67` `throw e;` ile aynen fırlatır. |
| `:73` | `orderService.markAsPaid(order.getId())` | Aynı `@Transactional` içinde siparişi `PAID` yapar. Hata olursa ödeme kaydı da rollback olur (atomiklik). |
| `:79-86` | `getPaymentByOrderId(orderId, principal)` | `getOrderEntityForAccess` (sahip **veya admin** okuyabilir); ödeme yoksa 404. |
| `:88-97` | `isOrderIdUniqueViolation(e)` | Sebep zincirinde Hibernate `ConstraintViolationException` kısıt adını, fallback olarak da en iç hata mesajını kontrol eder. |

### 3.2 `UserServiceImpl.java`

| Satır | Metot / Kod | Ne yapıyor / Dikkat noktası |
|---|---|---|
| `:53-68` | `createUser(UserCreateRequest)` | Admin'in yeni kullanıcı oluşturması. E-postayı `EmailNormalizer.normalize` ile küçük harfe çevirir (`:54`), `existsByEmail` bakar (`:56`), rol boşsa `Role.USER` atar (`:61`), şifreyi BCrypt'ler (`:63`). *(Not: `@Transactional` ve `existsByUsername` kontrolü eksik — Bölüm 7.)* |
| `:71-79` | `getUserById(id, principal)` | Admin değilse ve kendi ID'si değilse **404** (`userNotFound(id)`) — enumeration koruması. |
| `:82-92` | `getAllUsers(Pageable)` | Sıralama beyaz listesi (`USER_SORT_FIELDS`) + `findAllByDeletedAtIsNull`. |
| `:95-123` | `updateUser(id, request)` | Aktif kullanıcıyı bulur, e-postayı normalize eder, `existsByUsernameAndIdNot` ve `existsByEmailAndIdNot` ile çakışma kontrolü yapar (`:101-107`). Rol `ADMIN` dışına çekiliyorsa (`demoting`) ve `isLastAdmin` ise `409 LAST_ADMIN_PROTECTED` atar (`:109-113`). `:122` `saveOrThrowDuplicate` (`saveAndFlush`) ile kaydeder. |
| `:126-161` | `deleteUser(id, successorId)` | **1.** `findActiveUserOrThrow(id)`. **2.** Aktif sipariş (`PENDING`, `PAID`, `SHIPPED`) varsa `409 USER_HAS_ACTIVE_ORDERS` (`:131-133`, admin kilidinden önce!). **3.** `isLastAdmin(target)` (`FOR UPDATE`) ise `successorId` zorunlu (`:136`), kendisi olamaz (`:141`), aktif devralan `Role.ADMIN` yapılır (`:144-145`). **4.** Anonimleştirme (`deleted-<uuid>`, rastgele şifre hash, `Role.USER`, `deletedAt = now`, `:148-154`). **5.** Bağlı kayıt temizliği: `notificationRepository.deleteByUserId`, `userIdentityRepository.deleteByUserId`, `refreshTokenService.revokeAllForUser` (`:157-159`). |
| `:164-177` | `changePassword(userId, request)` | Kullanıcının mevcut şifresi varsa (`currentHash != null` — şifresiz/OAuth kullanıcı desteği) `passwordEncoder.matches` ile doğrular, uymazsa `CURRENT_PASSWORD_INVALID` atar (`:168-173`). Yeni şifreyi hash'ler ve **`refreshTokenService.revokeAllForUser(userId)`** ile tüm oturumları kapatır (`:175`). |
| `:179-184` | `isLastAdmin(User)` | Rol `ADMIN` değilse DB'ye gitmeden `false`; `ADMIN` ise `findAllByRoleForUpdate(Role.ADMIN).size() <= 1`. |
| `:196-203` | `saveOrThrowDuplicate(User)` | `saveAndFlush` ile UNIQUE ihlalini metot içinde yakalayıp `409 DUPLICATE_ENTRY` atar. |

### 3.3 `NotificationServiceImpl.java`

| Satır | Metot | Ne yapıyor |
|---|---|---|
| `:37-51` | `createNotification` | **Bilinçli erteleme [Faz 7 mesajlaşma]:** Henüz proje içinde hiçbir yerden çağrılmıyor; ileride sipariş/ödeme olaylarıyla tetiklenecek. |
| `:54-61` | `getUserNotifications` | `@Transactional(readOnly = true)`, `PageableValidator` (`id`, `createdAt`), yalnızca `principal.getId()` bildirimleri. |
| `:65-74` | `markAsRead` | `@Transactional`, `findByIdAndUserId(notificationId, principal.getId())` → başkasının bildirimi de olmayan bildirimle aynı 404'ü döner. `setIsRead(true)` dirty checking ile yazılır. |
| `:77-80` | `countUnread` | `countByUserIdAndIsReadFalse(principal.getId())`. |

---

## 4. Akış (`deleteUser` — son yönetici devri)

```text
DELETE /api/users/delete/{id}?successorId={varisId}   [@PreAuthorize ADMIN]
  └─ UserServiceImpl.deleteUser  [@Transactional]
        ├─ 1. findActiveUserOrThrow(id)                      (yoksa 404)
        ├─ 2. existsByUserIdAndStatusIn(PENDING/PAID/SHIPPED) (varsa 409)
        ├─ 3. isLastAdmin(target) → SELECT ... FOR UPDATE (tüm ADMIN satırları kilitlenir)
        │       ├─ successorId == null → 409 LAST_ADMIN_PROTECTED
        │       ├─ successorId == id   → 400 VALIDATION_ERROR
        │       └─ findActiveUserOrThrow(successorId) → role = ADMIN
        ├─ 4. target anonimleştirilir (deleted-<uuid>, rastgele şifre, USER, deletedAt=now)
        └─ 5. deleteByUserId (notifications + userIdentities) + revokeAllForUser (refresh_tokens)
              └─ COMMIT (tüm adımlar tek transaction'da atomik!)
```

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Ödeme akışı | Senkron ve doğrudan `SUCCESS` | Asenkron ödeme ağ geçidi (Stripe / Iyzico) + webhook + `Idempotency-Key` | Gerçek e-ticarette ödeme isteği önce `PENDING` açılır, banka webhook'u gelince `SUCCESS/FAILED` olur ve çift tıklamaya karşı `Idempotency-Key` başlığı kullanılır. |
| Kısıt ihlali ayrımı | `ConstraintViolationException.getConstraintName()` + mesaj fallback | PostgreSQL SQLState (`23505`) + kısıt adı eşleme | Projede kullanılan `PaymentServiceImpl.isOrderIdUniqueViolation` yaklaşımı sektörde standarttır. |
| Bildirim üretimi | Senkron servis metodu (henüz çağrılmıyor) | Spring `ApplicationEventPublisher` / `@TransactionalEventListener` veya Kafka/RabbitMQ | Bildirim gönderiminin sipariş/ödeme transaction'ını yavaşlatmaması veya bozmaması için olay güdümlü (event-driven) mimari tercih edilir (Faz 7 planıyla uyumlu). |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **`UserServiceImpl.saveOrThrowDuplicate`** (`:196-203`) | `PaymentServiceImpl`'deki kısıt adı ayrımı burada yok; her `DataIntegrityViolationException`'ı `409 DUPLICATE_ENTRY` yapıyor. | `PaymentServiceImpl`'deki gibi yalnızca `users_username_key` / `users_email_key` kısıtlarını 409'a çevirmek daha doğrudur. |
| 2 | **`UserServiceImpl.createUser`** (`:52-68`) | `@Transactional` yok, `existsByUsername` kontrolü yok ve `saveOrThrowDuplicate` yerine ham `save` kullanıyor (`:65`). Aynı kullanıcı adıyla admin yeni kullanıcı açarsa 409 yerine 500 `DataIntegrityViolationException` alır. | `@Transactional`, `existsByUsername` ve `saveOrThrowDuplicate` eklenmesi önerilir. |
| 3 | **`Payment.amount NUMERIC(38,2)`** (`V1:54`) | **Bilinçli erteleme.** | İlerleyen fazda `NUMERIC(10,2)` ile hizalanabilir. |
| 4 | **`NotificationService.createNotification` çağrılmıyor** | **Bilinçli erteleme [Faz 7 mesajlaşma].** | Mesajlaşma fazında olay dinleyicileriyle bağlanacaktır. |
| 5 | **Şifre değişikliğinde mevcut access token** (`UserServiceImpl.java:175`) | `revokeAllForUser` tüm refresh token'ları kapatır, ancak mevcut 15 dk'lık access token süresi dolana kadar geçerlidir (JWT'nin doğası). | Standart kabul edilir; anlık iptal gerekiyorsa `tokenVersion` eklenebilir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- `NotificationServiceImpl.createNotification` (`:37`) üzerinde `@Transactional` yok ve `userRepository.findById` kullanıyor (`findByIdAndDeletedAtIsNull` değil).
- `PaymentServiceImplTest.java:60` `PaymentMethod.values()[0]` kullanıyor (Modül 02'de not edildi; açık enum sabiti daha okunaklıdır).
- `UserServiceImpl` testleri `deleteUser` (9 test) için çok kapsamlı, ancak `createUser`, `updateUser`, `getUserById` ve `changePassword` için birim testi henüz yok; `NotificationServiceImpl` için de birim testi yok.

---

## 8. İlgili testler

| Test sınıfı | Test sayısı | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|---|
| `PaymentServiceImplTest` | 11 (2 `@ParameterizedTest` dahil) | Kontrol sırasını (`InOrder`: sahiplik → çift ödeme → kayıt → `markAsPaid`); `BigDecimal` ölçek bağımsızlığını (`100.0` == `100.00`); başkasının ödenmiş siparişinde bile 404 (409 değil); `PENDING` dışı durumlarda 400; tutar uyuşmazlığında 400; `payments_order_id_key` ihlalinde 409; **başka kısıt (`payments_method_check`) ihlalinde istisnanın 409'a çevrilmeden aynen iletildiğini** (`:229-243`); `getPaymentByOrderId` erişim/404/başarı. | Gerçek DB `UNIQUE` kısıtı yarışını ve `markAsPaid` hata verirse `Payment` kaydının rollback olduğunu (Mockito birim testi). |
| `UserServiceImplTest` | 9 (`deleteUser`) | Kullanıcı yok → 404; aktif sipariş → 409 (admin kilidinden önce!); sıradan kullanıcı anonimleşmesi + bildirim/kimlik/token temizliği; başka admin varsa `successorId`'siz silme; son admin için `successorId` yok (409), kendisi (400), bulunamadı (404), geçerli devralan (ADMIN atanır + hedef anonimleşir). | `createUser`, `updateUser`, `getUserById`, `changePassword` metotları ve gerçek `FOR UPDATE` eşzamanlılık kilidi. |

---

## 9. Mülakat soruları

1. **Ödeme oluştururken neden önce sahiplik kontrolü, sonra çift ödeme kontrolü yapılır?**
   Ters sırada yapılsaydı, başkasının ödenmiş siparişine istek atan saldırgan 404 yerine 409 ("ödeme zaten var") alır ve o sipariş ID'sinin var olduğunu + ödendiğini öğrenirdi (enumeration sızıntısı).
2. **`BigDecimal` karşılaştırmasında neden `equals()` yerine `compareTo() == 0` kullanılır?**
   `equals()` ölçeğe (ondalık basamak sayısına) de bakar: `100.0` ile `100.00` `equals` ile `false`, `compareTo` ile `0` (eşit) döner.
3. **`DataIntegrityViolationException` yakalayıp doğrudan `409 Conflict` dönmenin riski nedir?**
   `UNIQUE` dışındaki kısıt ihlalleri (`CHECK`, `NOT NULL`, `FOREIGN KEY`) de aynı istisnayı üretir; kısıt adı kontrol edilmezse gerçek sistem hataları kullanıcıya yanlışlıkla "kayıt zaten var" diye gösterilir.
4. **Kullanıcı silinirken neden `username` ve `email` anonimleştirilir?**
   Hem KVKK/GDPR gereği kişisel verileri temizlemek hem de `UNIQUE` kısıtı yüzünden aynı e-posta/kullanıcı adının gelecekte yeniden kayıt olmasını engellememek için.
5. **Şifre değiştirildiğinde neden `refreshTokenService.revokeAllForUser(userId)` çağrılır?**
   Hesap ele geçirilmişse saldırganın elindeki eski refresh token'larla oturumu yenilemeye devam etmesini anında kesmek için.

---

## 10. Kendini sına

1. `PaymentServiceImpl.createPayment` içinde `paymentRepository.save(payment)` sırasında `payments_method_check` kısıtı patlarsa kullanıcı hangi HTTP durum kodunu alır? Neden?
2. `UserServiceImpl.deleteUser` içinde aktif sipariş kontrolü (`:131`) neden `isLastAdmin` (`:135`) kontrolünden **önce** yapılır?
3. `EmailNormalizer.normalize` içinde neden `toLowerCase()` değil `toLowerCase(Locale.ROOT)` kullanılmıştır?
4. `UserServiceImpl.changePassword` (`:168`) neden `if (currentHash != null)` kontrolü yapmaktadır?
5. `NotificationServiceImpl.markAsRead` (`:68`) başkasının bildirimini engellemek için nasıl bir sorgu kullanır?

---

## 11. Alıştırma

**Kağıt-kalem analizi (kodu değiştirmeden):**
`UserServiceImpl.createUser` (`:52-68`) ile `UserServiceImpl.updateUser` (`:95-123`) metotlarını yan yana karşılaştırın:
1. Hangi kontroller `updateUser`'da var ama `createUser`'da yok?
2. İki admin aynı anda aynı `username` ile `createUser` çağırırsa şu an ne olur? (Hangi exception çıkar, `GlobalExceptionHandler` bunu hangi HTTP koduna çevirir?)

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Ödeme oluştururken hangi 4 kontrol hangi sırayla yapılır, eşzamanlı çift ödeme yarışında DB kısıtı nasıl devreye girer ve son yöneticinin silinmesi nasıl güvenli biçimde engellenir?"*

---

## Cevaplar

1. `500 Internal Server Error` (`INTERNAL_ERROR`). Çünkü `isOrderIdUniqueViolation(e)` yalnızca `payments_order_id_key` için `true` döner (`PaymentServiceImpl.java:66-68, 88-97`); diğer kısıt ihlalleri yeniden fırlatılır ve `GlobalExceptionHandler.handleGeneric` tarafından 500'e çevrilir.
2. Aktif siparişi olan bir yönetici zaten silinemeyeceği için gereksiz yere `SELECT ... FOR UPDATE` ile tüm admin satırlarını kilitlememek için (`UserServiceImplTest.java:145-157`).
3. Türkçe yerel ayarında (`tr_TR`) `I.toLowerCase()` noktasız `ı` üretir; `Locale.ROOT` dil bağımsız standart ASCII küçük harf dönüşümü sağlar (`EmailNormalizer.java:17`).
4. OAuth/harici kimlik sağlayıcıyla kayıt olmuş ve henüz yerel şifresi olmayan (`password == null`) kullanıcıların ilk kez şifre belirleyebilmesi için.
5. `notificationRepository.findByIdAndUserId(notificationId, principal.getId())` kullanır; bildirim başkasına aitse `Optional.empty()` döner ve olmayan bildirimle aynı 404 hatası fırlatılır.
