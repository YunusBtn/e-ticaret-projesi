# Modül 03 — Entity, Auditing, Soft Delete, @Version ve Repository

**Derinlik:** yüksek (veri katmanının kalbi). Kilit ve transaction konuları ayrıntılı ele alınmıştır; basit alanlar (sütun tanımları) gruplanarak özetlenmiştir.
**Dosyalar:** `entity/BaseEntity`, `User`, `Product`, `Order`, `OrderItem`, `Payment`, `Notification`, `RefreshToken`; `enums/*`; `repository/*` (7 arayüz); `config/JpaAuditingConfig`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Veritabanı bir arşiv deposu, **entity** o depodaki dosyanın (satırın) Java'daki **fotokopisidir**. **Repository** arşiv memuru gibidir: "şu numaralı dosyayı getir", "şunu kaydet" komutlarını yürütür. **Persistence context** (JPA'nın bellek içi izleme masası) ise memurun masasıdır: getirdiği dosyaları orada tutar ve **üzerinde bir değişiklik yapıldığında fark edip depoya kendiliğinden yazar**.

---

## 2. Kavramlar

### 2.1 Entity ve JPA/Hibernate
- **JPA** bir standart (arayüzler), **Hibernate** onun uygulaması. `@Entity` bir sınıfı tabloya bağlar; alan = sütun.
- **Neden var:** SQL'i elle yazıp `ResultSet` ile nesne doldurmak yerine nesneyle çalışırsın.
- **Dikkat:** Tablo şemasını Flyway kurar (Modül 02); entity yalnızca eşleşmek zorundadır.

### 2.2 Persistence context ve "dirty checking" (kirli kontrol)
Bir `@Transactional` metot içinde bir entity'yi getirip alanını değiştirirsen, `save()` çağırmasan bile transaction bitişinde Hibernate değişikliği fark eder ve `UPDATE` yazar. Buna **dirty checking** denir. Projede bunun canlı örnekleri var:
- `changeStatus` yalnızca `order.setStatus(target)` yapar, `save()` yok (`OrderServiceImpl.java:178`).
- `increaseStock` yalnızca `setStockQuantity` yapar (`ProductServiceImpl.java:63`).
- `deleteProduct` yalnızca `setDeletedAt` yapar (`ProductServiceImpl.java:83`).

**Bozulursa:** Metodun `@Transactional`'ı kalkarsa (ve entity dışarıdan yönetilmiyorsa) bu değişiklikler **sessizce kaydedilmez**. Bu yüzden servis metotlarındaki `@Transactional` bir "süs" değil, davranışın parçasıdır (Modül 07).

### 2.3 Flush, commit ve lifecycle callback — ÖNEMLİ

Üç ayrı kavram sıkça karıştırılır:

| Kavram | Anlamı |
|---|---|
| **persist** | Yeni entity'yi persistence context'e ekle (`save()` içinde `isNew` ise çağrılır). |
| **flush** | Bekleyen değişiklikleri **SQL olarak veritabanına gönder** (henüz kalıcı değil, transaction içinde). |
| **commit** | Transaction'ı bitir, değişiklikler kalıcı olur. Commit öncesi otomatik flush yapılır. |

**Soru:** `AuditingEntityListener` `createdAt/updatedAt`'i commit anında mı yoksa persist anında mı dolduruyor?

**Cevap: commit anında DEĞİL.** `AuditingEntityListener` (Spring Data JPA) JPA lifecycle callback'leriyle çalışır:
- `@PrePersist` → `touchForCreate`: yeni entity **persist edilirken, INSERT'ten hemen önce** `createdAt`'i (ve varsayılan davranışla `updatedAt`'i de) doldurur.
- `@PreUpdate` → `touchForUpdate`: var olan, değişmiş (dirty) entity **flush edilirken, UPDATE'ten hemen önce** `updatedAt`'i doldurur.

Bu davranış Spring Data dokümantasyonuna dayalı kaynaklarla doğrulanmıştır; Hibernate 7'ye özgü bir fark olup olmadığı yerel jar incelenerek kontrol edilmemiştir ⚠️ doğrulanmalı (en kesin doğrulama yolu: dev profilinde `show-sql` açıkken bir ürün güncelleyip `updated_at` değerinin UPDATE parametresinde göründüğünü gözlemlemektir).

**Bizim projede bunun anlamı:**
1. `orderRepository.save(order)` (`OrderServiceImpl.java:76`) → `Order` yeni (`version == null`) → persist → `@PrePersist` → tarihler dolar. `id` **IDENTITY** olduğundan Hibernate `id`'yi almak için INSERT'i `save()` sırasında hemen çalıştırır; yani tarih ataması commit'ten **çok önce**, `save()` çağrısının içinde olur.
2. Ürün stoğu düşünce (`decreaseStockAndGetProduct`) ürün dirty olur → `@PreUpdate` flush anında çalışır. Flush genelde commit sırasında olur, ama araya bir sorgu girerse Hibernate (varsayılan FlushMode AUTO) sorgudan önce de flush edebilir → `updatedAt` daha erken dolabilir. Yani "commit'te" demek yanlış; "flush'ta" demek doğru.
3. `OrderItem` ve `Payment`, `BaseEntity`'den türemediği için auditing'e hiç girmez (Bölüm 3).
4. **`@Modifying @Query` ile yazılan toplu (bulk) güncellemeler entity'ye hiç dokunmaz → listener çalışmaz.** Bu yüzden `RefreshTokenRepository` sorguları `updatedAt`'i elle set ediyor (`RefreshTokenRepository.java:19,24,31`). Bu çok iyi bir ayrıntı; auditing'in "sihrinin" sınırını gösteriyor.

Harita'daki adım [6] bu bulguya göre düzeltildi (`00-harita.md`).

### 2.4 `@MappedSuperclass` ve ortak alanlar
`BaseEntity`, kendi tablosu olmayan ama alt sınıfların tablolarına `created_at`/`updated_at` sütunlarını ekleyen ortak taban sınıftır. Olmasaydı her entity'ye iki alanı kopyalardın.

### 2.5 İlişkiler: `@ManyToOne`, `@OneToMany`, `mappedBy`
- **Sahip taraf (owning side):** Yabancı anahtarın (FK) sütununu tutan taraf → `OrderItem.order` (`@JoinColumn(name="order_id")`, `OrderItem.java:21-23`).
- **Ters taraf (inverse):** `Order.orderItems` `mappedBy = "order"` (`Order.java:31`): FK'yı karşı tarafın yönettiğini belirtir.
- **Bozulursa:** `orderItem.setOrder(order)` unutulursa `order_id` NULL kalır → `NOT NULL` ihlali. Projede `OrderServiceImpl.java:62` bunu yapıyor ✅.

### 2.6 LAZY ve EAGER (yükleme stratejisi)
- JPA'da `@ManyToOne` varsayılanı **EAGER**'dır (her seferinde ilişkiyi de çeker). Bu projede tüm `@ManyToOne/@OneToOne` açıkça **LAZY** yazılmış (`Order.java:23`, `OrderItem.java:21,25`, `Payment.java:24`, `Notification.java:21`, `RefreshToken.java:21`). Bu iyi: gereksiz sorgu yok.
- LAZY'nin bedeli: ilişkiye **transaction dışında** dokunursan `LazyInitializationException`. `spring.jpa.open-in-view=false` (`application.properties:27`) bunu bilerek sertleştirir; bu yüzden servisler `toResponse` dönüşümünü transaction **içinde** yapar (`OrderServiceImpl.java:78`).

### 2.7 N+1 problemi ve çözümleri
Bir sayfada 10 sipariş çektin; her birinin `user`'ına dokunursan 1 (liste) + 10 (her kullanıcı için) = **11 sorgu**. Buna N+1 denir.
Bu projede iki araç var:
- **`@EntityGraph(attributePaths = "user")`**: "bu sorguda `user`'ı da JOIN ile getir" (`OrderRepository.java:15,19`; `RefreshTokenRepository.java:15`). `OrderMapper` her sipariş için `user.id` ve `user.username` okuduğundan (`OrderMapper.java:13,15`) bu gerekli.
- **`default_batch_fetch_size=20`** (`application.properties:22`): lazy koleksiyonlar/ilişkiler 20'şerli toplu `IN (...)` sorgularıyla yüklenir. `orderItems` ve `product.name` (`OrderMapper.java:19-20`) için N+1'i hafifletir. Gerçek sorgu sayısı çalıştırılıp ölçülmemiştir ⚠️ doğrulanmalı (dev profilinde `show-sql` ile incelenebilir).

### 2.8 Soft delete (yumuşak silme)
Satırı silmek yerine `deleted_at` doldurulur. Neden: siparişler eski kullanıcıya/ürüne **bağlı kalmalı** (geçmiş bozulmasın), hukuki/analitik saklama, yanlışlıkla silmeyi geri alma.
- **Bu projede elle uygulanıyor:** Her sorguda `...AndDeletedAtIsNull` ekleniyor (`UserRepository.java:30,32,34`; `ProductRepository.java:12,14,16`).
- **Alternatif:** Hibernate'in `@SQLRestriction("deleted_at is null")` anotasyonu filtreyi **otomatik** her sorguya ekler. Artısı: unutamazsın. Eksisi: "silinmişi de getir" ihtiyacında daha zahmetli.
- **Bu projedeki zayıf nokta (öneri):** Filtre **adlandırma disiplinine** bağlı. Filtresiz metotlar duruyor: `findByEmail`, `findByUsername` (`UserRepository.java:18,20`) silinmiş kullanıcıyı da döndürür. İkisi de `main` kodunda **kullanılmıyor**; `findByUsername` yalnızca testte (`DatabaseMigrationTest.java:53`). Bugün zararsız ama yarın biri kullanırsa silinmiş kullanıcı "var" görünür. Kullanılmıyorsa silmek veya `...AndDeletedAtIsNull`'a çevirmek güvenli olur.
- **Kasıtlı filtresiz olanlar:** `existsByUsername/existsByEmail` (`UserRepository.java:22,36`) silinmişleri de sayar, çünkü silinen kullanıcı anonimleştiriliyor (`deleted-<uuid>`, `UserServiceImpl.java:142-143`) ve kullanıcı adı/e-posta boşa çıkıyor; bu tutarlı. `ProductServiceImpl.increaseStock` `findById` kullanıyor (`:61`), yani silinmiş ürüne de stok iade edebilir: sipariş iptalinde ürün silinmiş olsa bile iade işlenmeli, doğru ve bilinçli görünmektedir (kodda gerekçe yorumu bulunmadığı için bu çıkarımdır).

### 2.9 `@Version` — optimistic locking (iyimser kilitleme)
**Sorun (lost update):** İki alıcı aynı anda son 1 ürünü alıyor. İkisi de stoğu "1" okur, ikisi de "0" yazar; iki sipariş geçer, stok yetmez (**oversell**).
**İyimser kilit çözümü:** Her satırın `version` numarası var. `UPDATE products SET stock=?, version=version+1 WHERE id=? AND version=?`. İlk işlem sürümü 5→6 yapar; ikinci işlem hâlâ "5" bekliyor, `WHERE version=5` hiçbir satıra uymaz (0 satır etkilendi) → Hibernate **`OptimisticLockException`** atar → Spring bunu `OptimisticLockingFailureException`'a çevirir → projede `GlobalExceptionHandler.java:58-62` yakalayıp **409 CONCURRENT_UPDATE** döner ("lütfen tekrar deneyin").
- **İyimser** denmesinin nedeni: çakışma **nadir** varsayılır, kilit tutmaz, çakışınca reddeder (hızlıdır).
- **Projede:** `Product.version` (`Product.java:22-23`) ve `Order.version` (`Order.java:27-28`). Veritabanı tarafı: `version BIGINT NOT NULL DEFAULT 0` (`V1:22,32`).
- **`save()` yeni mi eski mi?** `version` sarmalayıcı tip (`Long`) olduğu için Spring Data "version == null ise yeni kayıt" kuralını kullanır (⚠️ doğrulanmalı: Spring Data JPA davranışı) → `Order`/`Product` ilk `save`'de persist yapılır.
- **Sınır (önemli):** `@Version` yalnızca **aynı satırı okuyup yazan transaction'lar** arasında çakışmayı yakalar. İstemci tarafında bayat veriyle `PUT` yaparsan (admin formu 10 dk önce açıldı) sunucu o anki taze satırı okuyup üzerine yazar, version uyuşur ve çakışma **görünmez**. Bilinçli ertelenen **"updateProduct'ta stok kör yazımı"** tam budur (`ProductServiceImpl.java:73`): stok alanını istemciden gelen değerle ezmek, o sırada satılan ürünleri siler. Riski: admin ürün adını düzeltirken eski stok değerini gönderirse arada verilen siparişlerin düşürdüğü stok geri "dolar". Çözümü (ertelenen faz): stoğu update isteğinden çıkarmak ya da `version`'ı istemciyle gönderip karşılaştırmak (ETag/If-Match tarzı) ⚠️ doğrulanmalı (sektörde yaygın desen).

### 2.10 Pessimistic locking (kötümser kilit): `PESSIMISTIC_WRITE`
- `SELECT ... FOR UPDATE`: satırları okurken **kilitler**; diğer transaction'lar bu satırlara yazamaz/aynı kilidi alamaz, sıra bekler. Kötümser: "çakışma muhtemel, önce kilitle".
- **Projede:** `UserRepository.findAllByRoleForUpdate` (`UserRepository.java:24-26`) tüm ADMIN satırlarını kilitler. Amaç **"son yönetici" kuralının yarışını** kapatmak: iki admin aynı anda birbirini silmeye kalkarsa ikisi de "başka admin var" görüp ikisi de silinebilir ve sistemde admin kalmaz. Kilit, ikisini sıraya dizer (`UserServiceImpl.java:153-158`; Modül 08).
- **Şart:** Bir transaction içinde çağrılmalı; yoksa `TransactionRequiredException`. `updateUser` ve `deleteUser` `@Transactional` (`UserServiceImpl.java:88,117`) ✅.
- **Neden burada kötümser, stokta iyimser?** Admin sayısı çok az ve kural kritik (sıfır admin felaket) → kilitlemeyi göze al. Stok satırları çok ve çakışma nadir → iyimser yeterli.

### 2.11 `EnumType.STRING`
Enum'ı DB'ye ismiyle (`'PENDING'`) yazar. Varsayılan `ORDINAL` sıra numarası (0,1,2) yazar; enum'a değer ortaya eklenirse eski kayıtların anlamı **sessizce kayar**. Projede tüm enum alanlarında `STRING` ✅ (`Order.java:38-40`, `Payment.java:31-37`, `User.java:31-33`, `Notification.java:31-33`). Sütun adları ve CHECK'ler için bkz. Modül 02.

### 2.12 Spring Data JPA ve sorgu türetme
`JpaRepository<Entity, IdTipi>` arayüzünü genişletmek `save`, `findById`, `findAll(Pageable)`, `count` gibi metotları **bedava** verir; uygulamayı Spring çalışma zamanında üretir. Metot adı sorguya çevrilir: `findByIdAndDeletedAtIsNull(id)` → `WHERE id=? AND deleted_at IS NULL`. `findByUserId` ise `user.id` yolunu çözer (`user` ilişkisinin `id`'si; sütun adından değil **Java alan yolundan**).

### 2.13 Lombok'un entity'lerdeki ayarı
| Anotasyon | Neden |
|---|---|
| `@Getter/@Setter` | Erişimciler; Hibernate ve mapper'lar kullanır. |
| `@NoArgsConstructor` | JPA **parametresiz kurucu** ister (nesneyi yansıtmayla yaratır). |
| `@AllArgsConstructor` | `@Builder`'ın ihtiyacı. |
| `@Builder` | `User.builder().username(..).build()` okunaklı kurma. |
| `@Builder.Default` (`Order.java:30`) | Builder, alan başlatıcısını (`= new ArrayList<>()`) **yok sayar**; bu anotasyon olmasa `orderItems` null olur ve `order.getOrderItems().add(...)` (`OrderServiceImpl.java:69`) `NullPointerException` verir. |

**`@Data` yok, bilerek (iyi):** `@Data` `equals/hashCode/toString` üretir; bunlar lazy ilişkilere dokunup yükleme patlatabilir veya iki yönlü ilişkide sonsuz döngü kurar. Projede `@Data` kullanılmaması doğru. Eksik olan: kendi `equals/hashCode` yok → entity'ler kimlik (referans) eşitliğiyle karşılaşır; `Set`'e koyma gibi durumlarda dikkat (şu an kullanılmıyor).

---

## 3. Kod turu

### 3.1 `BaseEntity.java`
| Satır | Ne yapıyor |
|---|---|
| `:16-17` | `@MappedSuperclass` + `@EntityListeners(AuditingEntityListener.class)`: bu sınıfın alanları alt tablolara eklenir ve lifecycle olayları auditing dinleyicisine gider. |
| `:20-22` | `createdAt`: `@CreatedDate`, `updatable=false` → bir kez yazılır, UPDATE'e girmez. |
| `:24-26` | `updatedAt`: `@LastModifiedDate`, her değişiklikte güncellenir. |

**Auditing'in çalışması için iki parça birlikte gereklidir:** (1) `@EntityListeners` (`BaseEntity.java:17`), (2) `@EnableJpaAuditing` (`JpaAuditingConfig.java:7`). Biri kaldırılırsa tarihler `null` kalır ve `NOT NULL` ihlaliyle insert patlar (Modül 02'deki sütunlar `NOT NULL`).

### 3.2 Entity'ler (özet tablo)

| Entity | Kalıtım | Dikkat edilecek |
|---|---|---|
| `User` (`User.java:14-36`) | `BaseEntity` | `email`/`username` `unique=true` (`:22,25`; bu bayrak yalnızca dokümantasyon, gerçek kısıtı Flyway kurar); `role` `STRING`; `deletedAt`; **`@Version` yok**. |
| `Product` (`Product.java:14-39`) | `BaseEntity` | `@Version` (`:22`); `price` `precision=10, scale=2` (`:31`); `deletedAt`. |
| `Order` (`Order.java:15-40`) | `BaseEntity` | `@Version` (`:27`); `orderItems` `cascade = ALL` (`:31`); `totalPrice`; `status`. |
| `OrderItem` (`OrderItem.java:13-34`) | **yok** | `order` ve `product` LAZY; `unitPrice` sipariş anındaki fiyatı dondurur. Auditing sütunu yok (V3 de eklemedi, tutarlı). |
| `Payment` (`Payment.java:16-40`) | **yok** | `order` `@OneToOne` `unique=true` (`:24-26`); `amount` hassasiyet belirtilmemiş (`:28-29`) → Hibernate varsayılanı. **Bilinçli ertelendi** (NUMERIC(38,2)); V1'in `(38,2)` olması bu varsayılandan geliyor gibi duruyor ⚠️ tahmin. |
| `Notification` (`Notification.java:13-33`) | `BaseEntity` | `isRead` (`Boolean`); `message` 500. |
| `RefreshToken` (`RefreshToken.java:13-38`) | `BaseEntity` | `tokenHash` 64, `familyId` 36 (V5 ile aynı), `usedAt`, `revokedAt`; mantık Modül 06'da. |

**`Order.orderItems` `cascade = ALL`:** `orderRepository.save(order)` kalemleri de kaydeder (`OrderServiceImpl.java:76`); ayrı `OrderItemRepository.save` gerekmez. `orphanRemoval` yok: listeden öğe çıkarmak DB'den silmez. Projede kalem silinmiyor (sipariş iptali statü değişikliğidir), bu yüzden sorun değil.

### 3.3 Repository'ler

| Repository | Önemli metotlar | Not |
|---|---|---|
| `UserRepository` | `findByIdAndDeletedAtIsNull` (`:30`), `findByUsernameAndDeletedAtIsNull` (`:34`, giriş için), `existsByUsernameAndIdNot/existsByEmailAndIdNot` (`:37-38`, güncellemede "başkası kullanıyor mu"), `findAllByRoleForUpdate` (`:24-26`) | `existsByRole` (`:28`) açılışta admin var mı bakar; silinmiş admin `USER`'a düşürüldüğü için (`UserServiceImpl.java:145`) sayıya girmez. |
| `ProductRepository` | `...DeletedAtIsNull`, `findAllByNameContainingIgnoreCaseAnd...` (`:16`) | `LIKE '%...%'` benzeri arama: normal indeks kullanamaz; küçük veride sorun yok, büyükte yavaşlar (öneri: trigram/Full-text) ⚠️ doğrulanmalı. |
| `OrderRepository` | `findByUserId`, `findAll(Pageable)` üzerine `@EntityGraph("user")` (`:15-20`); `existsByUserIdAndStatusIn` (`:22`) | `findAll` ezilmiş (`@Override`) ki EntityGraph tüm sipariş listesine uygulansın. |
| `PaymentRepository` | `findByOrderId` (`:10`) | `payments.order_id` UNIQUE olduğundan en fazla 1 sonuç (`Optional`). |
| `NotificationRepository` | `findByIdAndUserId` (`:13`), `countByUserIdAndIsReadFalse` (`:14`), `deleteByUserId` (`:16`), `findByUserId` (`:18`) | `findByIdAndUserId` hem bulma hem sahiplik kontrolü yapar (başkasının bildirimi → "bulunamadı"). `deleteByUserId` türetilmiş silme: önce satırları yükler, sonra tek tek siler (çok bildirimde yavaş); transaction şart. |
| `RefreshTokenRepository` | `findByTokenHash` + `@EntityGraph("user")` (`:15-16`); 3 adet `@Modifying @Query` UPDATE (`:18-33`) | **Atomik koşullu UPDATE** deseni (Modül 06). |
| `OrderItemRepository` | `findByid(Long)` (`:9`) | **Hiçbir yerde kullanılmıyor** (referans taraması), adı da garip (`findByid`); `JpaRepository.findById` zaten var. Silinebilir (öneri). |

**`@Modifying @Query` UPDATE'leri neden "bulk"?** Entity yüklemeden doğrudan SQL UPDATE çalıştırır. Üç sonucu vardır: (a) `@PreUpdate` çalışmaz → `updatedAt` elle set edilmiş; (b) `@Version` artmaz; (c) persistence context otomatik temizlenmez (`clearAutomatically` verilmemiş) → önceden yüklenmiş entity bayat kalabilir. Modül 06'da `rotate` akışında bunun sorun çıkarmadığı incelenir.

---

## 4. Akış (sipariş oluştururken veri katmanı)

```text
OrderServiceImpl.createOrder  @Transactional
  ├─ userRepository.findById            → SELECT users            (persistence context'e girer)
  ├─ productService.decreaseStock...    → SELECT products (deleted_at is null)
  │      setStockQuantity(...)  → entity "dirty"
  │      productRepository.save → zaten yönetilen, merge/no-op
  ├─ orderRepository.save(order)        → persist → @PrePersist (createdAt/updatedAt)
  │      IDENTITY ⇒ INSERT orders hemen; cascade ⇒ INSERT order_items
  ├─ orderMapper.toResponse             → (hâlâ transaction içinde: lazy erişim güvenli)
  └─ commit öncesi flush:
         dirty Product  → @PreUpdate (updatedAt) → UPDATE products ... WHERE id=? AND version=?
         → 0 satır ise OptimisticLockException → 409
```

---

## 5. Alternatifler ve sektör

| Konu | Burada | Alternatif | Not |
|---|---|---|---|
| Soft delete filtresi | Elle `DeletedAtIsNull` | `@SQLRestriction` (Hibernate) | Otomatik filtre unutma riskini azaltır; sektörde ikisi de görülür. |
| Stok eşzamanlılığı | `@Version` (iyimser) | Atomik `UPDATE ... SET stock = stock - ? WHERE stock >= ?`; kötümser kilit | Atomik UPDATE yüksek yükte çok yaygın ve çakışmasız; ama bu projede mantık entity üzerinde. ⚠️ doğrulanmalı (sektör eğilimi). |
| Auditing | Spring Data `@CreatedDate` | DB trigger'ı; Hibernate Envers (tam geçmiş) | Trigger uygulama dışı yazmalarda da çalışır. Envers "kim neyi ne zaman değiştirdi" tam tarih için. |
| `createdBy/updatedBy` | Yok | `@CreatedBy` + `AuditorAware` | Kurumsal projelerde "kim yaptı" önemlidir; burada kapsam dışı. |
| ID stratejisi | `IDENTITY` | `SEQUENCE` (toplu insert'e uygun), UUID | `IDENTITY` JDBC toplu insert'i engeller (her insert hemen çalışır) → `TestDataSeeder`'da 200 siparişi tek tek yazar, dev için sorun değil. |
| Entity ↔ DTO | MapStruct (Modül 04) | Manuel | — |

---

## 6. Güvenlik ve riskler

| # | Risk | Durum | Öneri |
|---|---|---|---|
| 1 | **updateProduct stok kör yazımı** (`ProductServiceImpl.java:73`) | **Bilinçli ertelendi.** Risk: admin güncellemesi eşzamanlı satışları siler, stok şişer/yanlış olur. | Stoğu update isteğinden ayır veya version karşılaştır. |
| 2 | Filtresiz `findByEmail/findByUsername` | Öneri (kullanılmıyor, ileride tuzak). | Sil ya da `AndDeletedAtIsNull` yap. |
| 3 | `findAllByRoleForUpdate` silinmiş kullanıcıları da kilitler/sayar (filtre yok) | Silinmiş admin rolü `USER`'a düşürüldüğü için pratikte sorun yok (`UserServiceImpl.java:145`). | Davranış bu bağımlılığa dayanıyor; yorumla belgele. |
| 4 | `@Modifying` sorgularında `clearAutomatically` yok | Şu an zararsız (Modül 06). | Sorgudan sonra aynı entity'yi kullanacaksan ekle. |
| 5 | Soft delete'te bağlı veri: kullanıcı silinince bildirimleri **gerçekten** siliniyor (`UserServiceImpl.java:149`), siparişler kalıyor | Bilinçli mantık (anonimleştirme + KVKK benzeri), Modül 08. | — |
| 6 | `OrderItem`/`Payment` için `createdAt` yok | Eksik değil, tasarım; ama "ne zaman oluştu" analitiği zor (`paidAt` var). | İhtiyaç olursa V6. |
| 7 | `Order.orderItems` `cascade=ALL` ama silme senaryosu yok | Zararsız. | `REMOVE` cascade'in anlamını bil. |
| 8 | Entity'lerde `equals/hashCode` yok | Şu an sorun yok. | `Set` kullanılacaksa `id` tabanlı tanımla. |

---

## 7. Fazlalıklar / eksikler (öneri)

- `OrderItemRepository` tamamen kullanılmıyor, `findByid` ismi hatalı yazılmış gibi (`OrderItemRepository.java:9`).
- `UserRepository.findByEmail` ve `findByUsername` `main`'de kullanılmıyor.
- `PaymentRepository` sonunda gereksiz boş satırlar (`:12-17`).
- `NotificationType` içinde `ORDER_DELETED`, `PAYMENT_FAILED`, `ORDER_UPDATED` projede üretilmiyor (bildirim üretimi zaten ertelendi, Faz 7).
- Eksik: `created_by`/`updated_by`, `Payment`/`OrderItem` auditing'i, entity `equals/hashCode`.

---

## 8. İlgili testler

| Test | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|
| `OrderStatusTest` (3 test) | Durum makinesi geçişleri (`canTransitionTo`) | Veritabanını içermez; saf birim. |
| `DatabaseMigrationTest` | `validate` geçiyor (entity ↔ şema); `User` kaydedilip okunabiliyor (admin) | `@Version`, auditing, soft delete filtreleri, `cascade`, `@EntityGraph` davranışlarını **sınamaz**. |
| Servis testleri (Mockito) | Repository'ler **taklit** (`when(...).thenReturn`) | Taklit edilen repository ile **gerçek JPA davranışı** (dirty checking, kilit, `@PrePersist`, SQL) hiç çalışmaz. |

**Önemli boşluk:** Projede `@DataJpaTest` yok. Yani auditing, `@Version` çakışması, `FOR UPDATE`, `@EntityGraph`, soft delete sorguları ve `DeletedAtIsNull` metotları **otomatik olarak hiç sınanmıyor**. Testcontainers altyapısı (`com.yunus.support`) bunun için hazır; Modül 11'de önerilecek.

---

## 9. Mülakat soruları

1. **Optimistic ve pessimistic lock farkı nedir, ne zaman hangisi?**
   Optimistic: kilit tutmaz, `version` ile çakışmayı commit'te yakalar; çakışma nadirse uygundur. Pessimistic: `SELECT ... FOR UPDATE` ile önceden kilitler; çakışma sık veya kritikse.
2. **`@PrePersist` ile `@CreatedDate` ilişkisi nedir? Tarih commit'te mi atanır?**
   Hayır; `AuditingEntityListener` JPA callback'leriyle persist/flush anında atar, commit'te değil.
3. **N+1 problemi nedir, nasıl çözülür?**
   Liste için 1 sorgu + her eleman için ilişki sorgusu. `@EntityGraph`/`JOIN FETCH`, batch fetch, DTO projeksiyonu ile çözülür.
4. **LAZY ve EAGER farkı; `open-in-view` nedir?**
   LAZY ilişkiyi ihtiyaç anında yükler (transaction açıkken). `open-in-view=true` kalırsa persistence context HTTP isteği boyunca açık kalır (bağlantı uzun tutulur); kapatmak LazyInit hatalarını görünür kılar.
5. **Soft delete'in avantaj/dezavantajı?**
   Geçmiş ve geri alma kolay, FK bozulmaz; ama her sorguda filtre unutulabilir, UNIQUE kısıtlar silinmişlerle çakışabilir (burada anonimleştirmeyle çözülmüş), tablo büyür.

---

## 10. Kendini sına

1. `OrderServiceImpl.changeStatus` neden `orderRepository.save(order)` çağırmadığı halde değişiklik veritabanına yazılıyor?
2. `createdAt` ne zaman dolar: `save()` çağrısında mı, commit'te mi? Neden?
3. İki kullanıcı aynı anda son 1 ürünü alırsa `@Version` hangi hatayı üretir ve kullanıcı ne görür?
4. `RefreshTokenRepository` sorguları neden `updatedAt`'i elle set ediyor?
5. `@Builder.Default` kaldırılırsa `createOrder`'da tam olarak ne olur?

---

## 11. Alıştırma

**Tahmin et, sonra dene (deneyden sonra değişiklikleri geri alın):**
1. `Order.java:30` satırındaki `@Builder.Default` anotasyonunu silin.
2. **Önce yazın:** Derleme uyarısı verir mi? `createOrder` çalışınca ve `OrderServiceImplTest` koşunca ne olur?
3. Derleyip test edin, tahmininizi karşılaştırın, sonra anotasyonu **geri koyun**.

**İsteğe bağlı kağıt-kalem:** `BaseEntity`'de `@EnableJpaAuditing` kaldırılırsa hangi SQL hatası görülür? (Cevap: `NOT NULL` ihlali, çünkü `created_at/updated_at` boş gider.)

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Bir ürünün stoğu düşürülürken veritabanında neler oluyor? (dirty checking, `updatedAt`, `@Version` ve iki kişi aynı anda alırsa ne olur)"*

---

## Cevaplar

1. Metot `@Transactional`; `order` entity'si persistence context'te **yönetiliyor**. Alan değişince Hibernate dirty checking ile flush sırasında `UPDATE` üretir (`OrderServiceImpl.java:178`).
2. `save()` sırasında (persist anında, `@PrePersist` ile, INSERT'ten önce). Commit'te değil. `IDENTITY` olduğu için INSERT zaten `save()` içinde çalışır.
3. İlk transaction version'ı artırır; ikincisinin `WHERE version=?` koşulu 0 satır etkiler → `OptimisticLockException` → `OptimisticLockingFailureException` → `GlobalExceptionHandler.java:58` ile 409 "Kayıt başka bir işlem tarafından değiştirildi, lütfen tekrar deneyin".
4. Toplu `@Modifying` UPDATE, entity'yi yüklemediği için `@PreUpdate`/auditing listener'ı çalışmaz; `updatedAt` otomatik güncellenmez.
5. Builder alan başlatıcısını yok sayar, `orderItems` `null` olur; `order.getOrderItems().add(...)` (`OrderServiceImpl.java:69`) `NullPointerException` verir. (Lombok ayrıca derleme uyarısı verir ⚠️ doğrulanmalı.)
