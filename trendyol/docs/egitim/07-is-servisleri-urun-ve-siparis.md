# Modül 07 — İş Servisleri I: Ürün ve Sipariş

**Derinlik:** yüksek (satır satır). Transaction sınırları, stok düşme/iade atomikliği, sipariş durum makinesi, fiyat güvenliği ve enumeration koruması ayrıntılı olarak incelenmiştir.
**Dosyalar:** `service/ProductService.java`, `service/ProductServiceImpl.java`, `service/OrderService.java`, `service/OrderServiceImpl.java`, `enums/OrderStatus.java`.

---

## 1. Bu modül ne işe yarar?

**Benzetme:** E-ticaret mağazasının **depo ve sipariş operasyon merkezidir**:
- **`ProductServiceImpl`** depo sorumlusudur: ürün ekler/günceller/soft-delete eder, sipariş geldiğinde raftan stok düşer, iptalde rafa geri koyar.
- **`OrderServiceImpl`** sipariş müdürüdür: sepeti alır, fiyatları **müşterinin söylediği değil etiketteki (veritabanındaki) fiyattan** hesaplar, stok yeterliyse siparişi açar ve durum geçişlerini denetler.
- **`OrderStatus`** ise kurallar panosudur: "Ödenmemiş sipariş kargoya verilemez; teslim edilmiş sipariş iptal edilemez."

---

## 2. Kavramlar

### 2.1 `@Transactional` ve Transaction Yayılımı (Propagation: `REQUIRED`)
- Bir metot `@Transactional` olduğunda içindeki tüm veritabanı işlemleri tek bir **atomik** paket ("ya hep ya hiç") içinde çalışır. Herhangi bir `RuntimeException` (`BusinessException`) fırlatıldığında Spring tüm işlemleri **rollback** eder.
- **Propagation `REQUIRED` (varsayılan):** `OrderServiceImpl.createOrder` (`@Transactional`) içinden `ProductServiceImpl.decreaseStockAndGetProduct` (`@Transactional`) çağrıldığında ikinci metot yeni bir transaction açmaz; **mevcut transaction'a katılır**.
- **Neden hayati?** 2 kalemli bir siparişte 1. ürünün stoğu düşülüp 2. üründe `INSUFFICIENT_STOCK` fırlatılırsa, tek transaction sayesinde 1. ürünün düşen stoğu da otomatik olarak **geri alınır**.
- **`@Transactional(readOnly = true)`:** Yalnızca okuma yapan metotlarda Hibernate'e "dirty checking yapmana gerek yok" ipucu verir (performans) ve yanlışlıkla yazmayı engellemeye yardımcı olur.

### 2.2 Durum Makinesi (State Machine)
Bir siparişin yaşam döngüsü rastgele sıçrayamaz; yalnızca izin verilen okları izleyebilir (`OrderStatus.java:7-15`):

```text
PENDING ──► PAID ──► SHIPPED ──► DELIVERED  (son durum)
   │
   └──► CANCELLED                           (son durum)
```

- `PAID → CANCELLED` geçişi **bilerek yoktur**: ödenmiş bir siparişin iptali ödeme iadesi (refund) gerektirir; bu projede refund akışı bulunmadığından iptal yalnızca `PENDING` durumundayken mümkündür.

### 2.3 Fiyat Güvenliği ve Fiyat Dondurma
- `OrderRequest` yalnızca `productId` ve `quantity` alır; fiyat almaz. Fiyat her zaman veritabanındaki `Product.price` alanından okunur (`OrderServiceImpl.java:65`). İstemci fiyatı manipüle edemez.
- `OrderItem.unitPrice` alanına kopyalandığı için ürünün fiyatı haftalar sonra değişse bile geçmiş siparişin tutarı bozulmaz.

### 2.4 Enumeration Koruması (404 vs 403) ve Admin "Okuma Sahibi" Kuralı
- Başkasına ait bir siparişe erişmeye çalışan kullanıcıya `403 Forbidden` değil **`404 Not Found`** (olmayan siparişle birebir aynı mesaj) dönülür (`OrderServiceImpl.java:135-137, 165-170`). Böylece saldırgan hangi sipariş ID'lerinin sistemde var olduğunu tarayarak (ID enumeration) keşfedemez.
- **Admin ayrımı:** Yönetici, destek/denetim amacıyla başkasının siparişini **okuyabilir** (`assertCanAccess`, `:165-171`), ancak başkasının adına **iptal veya ödeme yapamaz** (`getOrderEntityForOwner`, `:133-139`).

---

## 3. Kod turu (satır satır)

### 3.1 `OrderStatus.java`

| Satır | Kod | Ne yapıyor |
|---|---|---|
| `:4` | `PENDING, PAID, SHIPPED, DELIVERED, CANCELLED;` | 5 geçerli sipariş durumu. |
| `:7-15` | `canTransitionTo(OrderStatus target)` | Java `switch` ifadesiyle geçerli geçişleri döndürür. Tüm sabitler açıkça yazıldığı için yeni bir durum eklendiğinde derleyici güncellemeye zorlar. `target == null` ise `false` döner (NPE atmaz). |

### 3.2 `ProductServiceImpl.java`

| Satır | Metot / Kod | Ne yapıyor, neden böyle, olmasaydı ne olurdu |
|---|---|---|
| `:25` | `DEFAULT_SORT_FIELD = Set.of(...)` | Sıralama beyaz listesi (`PageableValidator` ile). |
| `:32-37` | `createProduct` (`@Transactional`) | `productMapper.toEntity` → `save` → `toResponse`. |
| `:40-43` | `getProductById` (`readOnly = true`) | `findActiveProductOrThrow(id)` (`deletedAt IS NULL`) ile silinmiş ürünü gizler. |
| `:46-56` | `getAllProducts` (`readOnly = true`) | Sıralama doğrulaması yapar; `name` boş/null ise tüm aktif ürünler, doluysa büyük/küçük harf duyarsız arama (`ContainingIgnoreCaseAndDeletedAtIsNull`). |
| `:59-64` | `increaseStock(productId, quantity)` | **`productRepository.findById(productId)`** kullanır (`DeletedAtIsNull` DEĞİL!). Sipariş verildikten sonra ürün soft-delete edilmiş olsa bile sipariş iptalinde stok iadesi hata vermeden tamamlanır. `save()` çağrılmaz; dirty checking yazar. |
| `:67-77` | `updateProduct(id, request)` | Aktif ürünü bulur, 4 alanı günceller. **Bilinçli erteleme (`:73`):** `existing.setStockQuantity(request.getStockQuantity())` stok kör yazımıdır (Modül 03'te tartışıldığı gibi, eşzamanlı satışlarda düşen stoğu ezebilir). |
| `:80-85` | `deleteProduct(id)` | Aktif ürünü bulup `deletedAt = LocalDateTime.now()` set eder (soft delete). |
| `:88-103` | `decreaseStockAndGetProduct(productId, quantity)` | `:90` Aktif ürünü bulur (silinmiş ürün satın alınamaz). `:93-98` `stockQuantity < quantity` ise `409 INSUFFICIENT_STOCK` fırlatır. `:100-102` Stoğu düşüp kaydeder; eşzamanlı iki satın alma `@Version` ile çakışırsa 409 `CONCURRENT_UPDATE` döner. |

### 3.3 `OrderServiceImpl.java`

**`createOrder(OrderRequest, UserPrincipal)` (`:40-79`, `@Transactional`):**
- `:42-44` `userRepository.findById(principal.getId())` ile sipariş sahibini yükler (yoksa 404).
- `:46-49` `Order` nesnesini `status = OrderStatus.PENDING` ile kurar.
- `:51` `BigDecimal total = BigDecimal.ZERO;`
- `:53-72` Her kalem için:
  - `:56-59` `productService.decreaseStockAndGetProduct(productId, quantity)` → hem stok düşer hem taze `Product` döner.
  - `:61-66` `OrderItem` kurulur: `order(order)` (FK için zorunlu), `product(product)`, `quantity`, **`unitPrice(product.getPrice())`** (fiyat DB'den!).
  - `:69` `order.getOrderItems().add(orderItem)` (cascade ALL ile kaydedilebilmesi için).
  - `:71` `total = total.add(orderItem.getUnitPrice().multiply(BigDecimal.valueOf(itemRequest.getQuantity())))`.
- `:74-78` `order.setTotalPrice(total)` → `orderRepository.save(order)` → `orderMapper.toResponse(savedOrder)` (transaction içinde map edilir → LAZY güvenli).

**`markAsPaid(Long orderId)` (`:82-85`, `@Transactional`):**
- `changeStatus(findOrderOrThrow(orderId), OrderStatus.PAID)` — `PaymentServiceImpl` ödeme kaydından sonra çağırır.

**`cancelOrder(Long orderId, UserPrincipal principal)` (`:88-100`, `@Transactional`):**
- `:90` `getOrderEntityForOwner(orderId, principal)` → yalnızca gerçek sahip geçer; yabancı **veya admin** 404 alır.
  *(Not: Aynı sınıf içinden çağrıldığı için `getOrderEntityForOwner` üzerindeki `@Transactional(readOnly = true)` AOP proxy'sine takılmaz; mevcut yazılabilir `cancelOrder` transaction'ı içinde koşar.)*
- `:92` `changeStatus(order, OrderStatus.CANCELLED)` → `PENDING` değilse 409 atar ve stok iadesi döngüsüne hiç girilmez.
- `:94-98` Her kalemin stoğu `productService.increaseStock` ile iade edilir.

**Okuma ve durum güncelleme metotları:**
- `getOrderById` (`:103-108`): `findOrderOrThrow` → `assertCanAccess` (sahibi veya admin; değilse 404).
- `getOrdersByUser` (`:111-115`) ve `getAllOrders` (`:151-155`): `PageableValidator.validateSort` + `@EntityGraph("user")` ile sayfalı liste.
- `updateOrderStatus` (`:119-129`): `:122-125` Yönetici yalnızca `SHIPPED` veya `DELIVERED` hedefini gönderebilir (diğer hedeflerde DB'ye gitmeden `400 VALIDATION_ERROR`). Ardından `findOrderOrThrow` → `changeStatus` (`PAID → SHIPPED`, `SHIPPED → DELIVERED`).
- `getOrderEntityForOwner` (`:132-139`) ve `getOrderEntityForAccess` (`:142-147`): `PaymentServiceImpl`'in `OrderRepository`'ye doğrudan bağımlı olmadan sahiplik/erişim kurallarını yeniden kullanması için dışa açılmıştır.

---

## 4. Akış (`createOrder` — stok yetersizliğinde rollback)

```text
OrderController.createOrder
  └─ OrderServiceImpl.createOrder  [@Transactional — TX #1 başlar]
        ├─ 1. UserRepository.findById(userId)
        ├─ 2. Kalem 1: ProductServiceImpl.decreaseStockAndGetProduct(urun1, 2)  [TX #1'e katılır]
        │       └─ urun1 stoğu 10 → 8 (flush/commit bekliyor)
        ├─ 3. Kalem 2: ProductServiceImpl.decreaseStockAndGetProduct(urun2, 5)  [TX #1'e katılır]
        │       └─ stok 1 < 5 → throw BusinessException(INSUFFICIENT_STOCK)
        └─ TX #1 ROLLBACK! (urun1 stoğu 10 olarak kalır, sipariş kaydedilmez)
              └─ GlobalExceptionHandler → 409 Conflict
```

---

## 5. Alternatifler ve sektör

| Konu | Bu projede | Alternatif | Not |
|---|---|---|---|
| Stok düşme eşzamanlılığı | `@Version` (iyimser kilit) | Atomik SQL `UPDATE products SET stock = stock - :qty WHERE id = :id AND stock >= :qty` | İyimser kilit çok sıcak (flash sale) ürünlerde sık 409 üretir; atomik UPDATE yüksek eşzamanlılıkta daha az çakışır. |
| Sipariş durum makinesi | Enum üzerinde `canTransitionTo` | Spring Statemachine / durum tasarım deseni | 5 durumlu bir akış için enum içi `switch` en temiz, en okunabilir ve bağımlılıksız yaklaşımdır. |
| Ödenmiş sipariş iptali | Yasak (`PAID → CANCELLED` yok) | İptal + ödeme iadesi (refund) + telafi akışı (Saga) | Gerçek ödeme ağ geçidi entegrasyonunda refund/iade ayrı bir iş akışıdır. |

---

## 6. Güvenlik ve riskler

| # | Bulgu | Durum | Öneri |
|---|---|---|---|
| 1 | **`updateProduct` stok kör yazımı** (`ProductServiceImpl.java:73`) | **Bilinçli erteleme.** Risk: admin ürün bilgilerini güncellerken arada satılan ürünlerin düşürdüğü stoğu eski değerle ezebilir. | Stoğu ayrı bir stok ayarlama ucuna taşımak veya `version` doğrulaması eklemek. |
| 2 | **Aynı ürünün sepette iki kez gönderilmesi** (`OrderServiceImpl.java:53-72`) | Düşük risk. `items` listesinde aynı `productId` iki kez gelirse stok toplamda doğru düşer ama `order_items`'ta aynı ürün için iki ayrı satır oluşur. | İstenirse kalemler `productId`'ye göre birleştirilebilir veya yinelenen ürün reddedilebilir. |
| 3 | **`createOrder` içinde `userRepository.findById`** (`OrderServiceImpl.java:42`) | Düşük risk (`JwtFilter` zaten `deletedAt IS NULL` kontrolü yapıyor). | Tutarlılık için `findByIdAndDeletedAtIsNull` kullanılabilir. |
| 4 | **`BusinessException` önek tutarsızlığı** (`OrderServiceImpl.java:124,176`) | Modül 04'teki açık bulgu (`" - yönetici..."`, `"- " + ...`). | `BusinessException` kurucusu standartlaştırıldığında temizlenmelidir. |

---

## 7. Fazlalıklar / eksikler (öneri)

- `ProductServiceImpl` için birim testi yok (`ProductServiceImplTest` bulunmuyor); stok düşme, yetersiz stok, soft delete ve arama davranışları yalnızca dolaylı olarak kapsanıyor.
- `decreaseStockAndGetProduct` (`ProductServiceImpl.java:102`) içinde zaten yönetilen entity üzerinde `productRepository.save(product)` çağrılıyor; `@Transactional` içinde dirty checking bunu zaten yapar (zararsız ama `increaseStock:63`'te `save` yokken burada olması küçük bir stil farkı).

---

## 8. İlgili testler

| Test sınıfı | Test sayısı | Ne kanıtlıyor | Ne kanıtlamıyor |
|---|---|---|---|
| `OrderStatusTest` | 3 (25 kombinasyonluk tam matris) | 5×5 = 25 tüm geçiş kombinasyonu, son durumların kilitliliği, `null` hedef güvenliği. | — (kendi kapsamında tam kapsama). |
| `OrderServiceImplTest` | 19 | `getOrderById` sahiplik/admin/404 + **enumeration koruması** (başkasının siparişi ile olmayan siparişin birebir aynı `ErrorType` ve mesajı verdiği, `:177-195`); `getOrderEntityForOwner`'da admin'in bile 404 aldığı; `updateOrderStatus` yasak hedefleri ve `PENDING→SHIPPED` reddi; `markAsPaid`; `cancelOrder` stok iadesi sırası ve geçersiz durumda iade yapılmadığı; `createOrder` DB fiyatıyla toplam hesap (`159.97`) ve 2. üründe stok hatasında `save` yapılmadığı. | **Gerçek rollback ve `@Version` çakışmasını kanıtlamaz!** `ProductService` mock'lu olduğu için 2. üründe hata olunca 1. ürünün DB stoğunun gerçekten geri alındığı yalnızca entegrasyon testiyle kanıtlanabilir. |

---

## 9. Mülakat soruları

1. **İki kalemli bir siparişte 1. ürünün stoğu düştükten sonra 2. üründe yetersiz stok hatası alınırsa 1. ürünün stoğu ne olur?**
   `createOrder` ve `decreaseStockAndGetProduct` varsayılan `REQUIRED` yayılımıyla aynı transaction'da koşar. `BusinessException` (`RuntimeException`) fırlatıldığında transaction rollback edilir ve 1. ürünün stoğu eski haline döner.
2. **Neden başkasının siparişine erişmeye çalışan kullanıcıya 403 yerine 404 dönülür?**
   ID enumeration saldırısını önlemek için. 403 dönülseydi saldırgan "bu ID'li sipariş gerçekten var ama başkasının" bilgisini öğrenirdi.
3. **Sipariş kaleminde (`OrderItem`) neden ürünün fiyatı `unitPrice` olarak ayrıca saklanır?**
   Ürünün liste fiyatı sonradan zamlanabilir veya indirime girebilir; geçmiş siparişlerin fatura tutarı değişmemelidir.
4. **Aynı sınıf içindeki bir `@Transactional` metot diğer `@Transactional(readOnly = true)` metodu çağırırsa `readOnly` geçerli olur mu?**
   Hayır. Spring AOP proxy dış çağrıları yakalar; `this` üzerinden yapılan iç çağrıda (self-invocation) yeni transaction ayarı devreye girmez, çağıranın mevcut transaction'ı devam eder.
5. **`increaseStock` neden `findByIdAndDeletedAtIsNull` yerine `findById` kullanır?**
   Bir sipariş oluşturulduktan sonra ürün soft-delete edilmiş olabilir; sipariş iptal edildiğinde silinmiş ürüne stok iadesi hata vermeden tamamlanabilmelidir.

---

## 10. Kendini sına

1. Bir admin, `userId=5` olan kullanıcının `PENDING` durumundaki siparişini `PATCH /api/orders/{id}/cancel` ile iptal etmek isterse ne olur? Neden?
2. `OrderServiceImpl.updateOrderStatus(10L, OrderStatus.PAID)` çağrılırsa veritabanına herhangi bir sorgu atılır mı? Hangi hata döner?
3. `ProductServiceImpl.createProduct` ile yeni bir ürün eklendikten sonra `deleteProduct` çağrıldığında satır tablodan silinir mi? Başka bir kullanıcı bu ürünü sipariş edebilir mi?
4. `OrderServiceImpl.createOrder` içinde fiyat neden `OrderItemRequest`'ten alınmamaktadır?
5. `OrderServiceImplTest.stokYetersiz_hataIletilir_siparisKaydedilmez` (`:420-435`) testi 1. ürünün stoğunun veritabanında geri alındığını kanıtlar mı?

---

## 11. Alıştırma

**Tahmin et, sonra dene (deneyden sonra değişiklikleri geri alın):**

1. `OrderServiceImpl.java:167` satırındaki `if (!isOwner && !principal.isAdmin())` koşulunda `throw orderNotFound(order.getId());` yerine geçici olarak `throw new BusinessException(ErrorType.ACCESS_DENIED);` yazdığınızı düşünün (veya deneyin).
2. **Önce yazılı tahmin edin:** `OrderServiceImplTest` içinde hangi 2 test başarısız olur?
3. Testi çalıştırıp gözlemleyin ve değişikliği **geri alın**.

---

## 12. Kendi cümlelerinle

**4–5 cümleyle** özetleyin: *"Bir kullanıcı 2 ürünlü sipariş verdiğinde `OrderServiceImpl` ve `ProductServiceImpl` nasıl birlikte çalışır, fiyat nasıl belirlenir ve ikinci ürünün stoğu yetmezse veritabanı nasıl tutarlı kalır?"*

---

## Cevaplar

1. `404 Not Found` alır (`OrderServiceImpl.java:90, 135-137`). Admin okuma için yetkili sayılır ama başkası adına iptal yapamaz; `getOrderEntityForOwner` yalnızca gerçek sahibi kabul eder.
2. Hayır, DB'ye hiç gidilmez (`OrderServiceImpl.java:122-125`). Yönetici yalnızca `SHIPPED` veya `DELIVERED` hedefine geçebildiği için `400 VALIDATION_ERROR` döner (`OrderServiceImplTest.java:230-238`).
3. Hayır, `deletedAt` sütunu doldurulur (soft delete). Hayır, sipariş edemez çünkü `decreaseStockAndGetProduct` yalnızca aktif ürünleri (`findByIdAndDeletedAtIsNull`) getirir (`ProductServiceImpl.java:90,107`).
4. İstemciden gelen veriye güvenilmez; saldırgan fiyatı 0.01 TL gönderip ürünü bedavaya alabilirdi. Fiyat her zaman DB'den okunur (`OrderServiceImpl.java:65`).
5. Hayır. Test `ProductService`'i mock'ladığı için gerçek Spring transaction rollback mekanizması çalışmaz; yalnızca `orderRepository.save`'in çağrılmadığını kanıtlar.
