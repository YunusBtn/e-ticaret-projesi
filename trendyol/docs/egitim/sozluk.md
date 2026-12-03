# Sözlük

Her modülde geçen yeni terimler alfabetik olarak biriktirilir. (Son güncelleme: Modül 01)

| Terim | Açıklama | Modül |
|---|---|---|
| Annotation processor | Derleme sırasında anotasyonlara bakıp kod üreten araç (Lombok, MapStruct). | 01 |
| Auto-configuration | Spring Boot'un classpath'e bakıp bean'leri kendiliğinden kurması. | 01 |
| Base64 | İkili veriyi metin olarak yazma biçimi; JWT anahtarı bu biçimde verilir. | 01 |
| BOM (Bill of Materials) | Birbiriyle uyumlu kütüphane sürümlerinin merkezi listesi; Boot'un parent POM'u bunu sağlar. | 01 |
| Component scan | Belirli paketlerdeki `@Component/@Service` vb. sınıfları otomatik bulma. | 01 |
| `ddl-auto=validate` | Hibernate'in şemayı değiştirmeden yalnızca entity'lerle uyumunu doğrulaması. | 01 |
| Fail fast | Yanlış yapılandırmada sessizce devam etmek yerine hemen hata verip durmak. | 01 |
| Lombok | Getter/setter/constructor gibi tekrar eden kodu derleme zamanında üreten kütüphane. | 01 |
| MapStruct | Entity ↔ DTO dönüşüm kodunu derleme zamanında üreten kütüphane. | 01 |
| Maven | Bağımlılıkları indiren ve projeyi derleyen/paketleyen araç. | 01 |
| Ortam değişkeni (environment variable) | İşletim sisteminin/konteynerin uygulamaya verdiği ayar değeri; sırlar için kullanılır. | 01 |
| `pom.xml` | Maven'ın proje tarif dosyası (bağımlılıklar, derleme ayarları). | 01 |
| Profil (profile) | Ortama özel ayar seti (dev, test, prod); `SPRING_PROFILES_ACTIVE` ile seçilir. | 01 |
| Relaxed binding | `SPRING_DATASOURCE_URL` gibi ortam değişkeni adının `spring.datasource.url` ayarına eşlenmesi. | 01 |
| Scope (bağımlılık kapsamı) | Bir kütüphanenin hangi aşamada kullanılacağı: compile, runtime, test, optional. | 01 |
| Secret (sır) | Şifre, anahtar gibi sızmaması gereken değer. | 01 |
| Starter | Bir işi yapmak için gereken kütüphane demetini tek bağımlılıkla getiren Boot paketi. | 01 |
| Yer tutucu (`${...}`) | Ayar değerini başka bir kaynaktan (çoğunlukla ortam değişkeni) alma sözdizimi; `:` sonrası varsayılandır. | 01 |
