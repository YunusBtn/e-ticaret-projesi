# Modül 13 — CI/CD: GitHub Actions, GHCR ve Depo Güvenliği

**Derinlik:** orta (iş görecek kadar). Amaç DevOps uzmanlığı değil; her değişikliğin otomatik test edilip paketlenmesini ve `main`'in korunmasını anlamak.
**Dosyalar:** `.github/workflows/ci.yml`, `.github/dependabot.yml`, `trendyol/pom.xml` (Surefire ayarı), GitHub ayarları (ruleset, güvenlik).

---

## 1. Bu modül ne işe yarar?

**Benzetme:** Bir matbaa düşün:
- **`main`** basılmış kitaptır; üzerine doğrudan yazılmaz.
- **Dal (branch)** taslak defterdir; değişiklik orada yapılır.
- **PR (Pull Request)** "bu taslağı kitaba ekleyelim" başvurusudur.
- **CI** başvuruyu inceleyen robot editördür: derler, 239 testi koşar, Docker image'ı dener. Biri kırmızıysa kitaba ekleme butonu kilitli kalır.
- **GHCR** kitabın hazır baskılarının durduğu depodur: her `main` güncellemesinden sonra yeni bir Docker image oraya konur.
- **Dependabot ve secret scanning** güvenlik görevlileridir: eskiyen/açığı olan kütüphaneyi ve yanlışlıkla yazılmış şifreyi yakalar.

---

## 2. Kavramlar

### 2.1 CI, Continuous Delivery, Continuous Deployment
```text
CI ─────────────────► Continuous Delivery ─────────► Continuous Deployment
derle + test et        kuruluma HAZIR paket üret      sunucuya OTOMATİK kur
✅ var                 ✅ var (GHCR image)             ❌ ertelendi (sunucu yok)
```
- **CI (Continuous Integration):** Her değişiklik otomatik derlenir ve test edilir. Hata erken ve küçükken yakalanır (**fail fast**).
- **Continuous Delivery:** Her başarılı değişiklikten kuruluma hazır paket çıkar; canlıya alma bir insan kararıdır.
- **Continuous Deployment:** Paket otomatik olarak canlı sunucuya kurulur. Fark: **canlıyı kim tetikliyor** (insan mı, otomasyon mu).

### 2.2 GitHub Actions'ın parçaları
| Terim | Anlamı | Bizde |
|---|---|---|
| **Workflow** | Otomasyon tarifi (YAML dosyası) | `.github/workflows/ci.yml` |
| **Trigger (`on`)** | Ne zaman çalışacağı | `main`'e push ve `main`'e açılan PR |
| **Job** | Ayrı bir makinede çalışan iş | `test`, `image`, `dependency-graph` |
| **Runner** | Job'u çalıştıran geçici makine | `ubuntu-latest` (GitHub'ın; her job sıfırdan açılır) |
| **Step** | Job içindeki tek adım | `uses:` hazır action çağırır, `run:` komut çalıştırır |
| **`needs`** | Job sırası/bağımlılığı | `image`, `test` yeşil değilse başlamaz |
| **Status check** | Job sonucunun PR'da görünen ✅/❌ hali | "Derle ve test et", "Docker image" |

### 2.3 Maven Wrapper ve yaşam döngüsü
- **`./mvnw`**: Projenin istediği Maven sürümünü indirip kullanan betik. Runner'a Maven kurmaya gerek kalmaz; herkes aynı sürümü kullanır. Linux'ta çalışması için çalıştırma izni (`100755`) gerekir.
- **`verify`** fazı: `validate → compile → test → package → verify` sırasını baştan sona koşar. Bir faz kırılırsa sonrası çalışmaz.
- `-B` (batch: etkileşimsiz, renksiz log), `-ntp` (no transfer progress: indirme satırlarını gizle).

### 2.4 En az yetki (least privilege) ve `GITHUB_TOKEN`
- Workflow'un tamamı `contents: read` ile başlar; yetki **yalnızca ihtiyacı olan job'a** verilir (`image` → `packages: write`, `dependency-graph` → `contents: write`).
- **`GITHUB_TOKEN`**: GitHub'ın her koşuya verdiği, iş bitince geçersizleşen geçici anahtar. Kendi şifreni/kişisel token'ını secret olarak eklemene gerek kalmaz.

### 2.5 Docker image, registry, etiket
- **Registry**: Image deposu. **GHCR** = GitHub Container Registry (`ghcr.io`).
- **Etiket (tag)**: Image'ın sürüm adı. `latest` = en son `main`; `sha-xxxxxxx` = belirli bir commit'e ait, değişmeyen sürüm (geri dönmek için bu kullanılır).
- PR'da image **derlenir ama gönderilmez** (Dockerfile bozulmuş mu diye kontrol); `main`'e push'ta derlenip gönderilir.

### 2.6 Branch koruması (ruleset)
`main-koruma` kuralları: doğrudan push yasak (**GH013** hatası), PR zorunlu, iki status check zorunlu, yalnızca squash merge, force push ve dal silme yasak.
- **Squash merge**: PR'daki tüm commit'leri tek commit'e ezip `main`'e ekler → `main` geçmişi PR başına tek satır olur.
- Squash yeni bir commit ürettiği için yereldeki dal "birleşmemiş" görünür → `git branch -d` reddeder, **`-D`** gerekir.

### 2.7 Bağımlılık güvenliği
- **CVE**: Kamuya açıklanmış güvenlik açığının kimlik numarası.
- **Dependency graph**: Projenin kullandığı tüm kütüphaneler. **Doğrudan (direct)**: `pom.xml`'e senin yazdığın. **Geçişli (transitive)**: onların getirdiği (Tomcat, Jackson gibi).
- **Dependabot alerts**: Grafikte açıklı sürüm görürse uyarır. **Security updates**: açığı kapatan PR'ı kendisi açar. **Version updates**: `dependabot.yml`'deki takvime göre rutin güncelleme PR'ları açar.
- **Secret scanning + push protection**: Bilinen sağlayıcıların anahtar kalıplarını (AWS, GitHub token vb.) arar; push protection, bulursa push'u **gönderilmeden** durdurur. Kendi uydurduğun bir şifreyi tanımaz → `.env`'i asla commit'leme kuralı hâlâ geçerli.

---

## 3. Dosya turu

### 3.1 `.github/workflows/ci.yml`
| Satır | Kod | Ne yapıyor, neden |
|---|---|---|
| `:3-7` | `on: push / pull_request` (`main`) | PR açılınca ve `main`'e merge olunca çalışır. |
| `:9-10` | `permissions: contents: read` | Varsayılan yetki sadece okuma (en az yetki). |
| `:17-19` | `working-directory: trendyol` | Maven projesi Git kökünde değil, alt klasörde. |
| `:24-28` | `setup-java` + `cache: maven` | Temurin 21 kurar; `~/.m2` önbelleği sayesinde kütüphaneler her seferinde indirilmez. |
| `:30` | `./mvnw -B -ntp verify` | Derle + 239 test. Kırmızıysa PR kilitlenir. |
| `:34` | `needs: test` | Test geçmeden image derlenmez. |
| `:37-39` | `packages: write` | GHCR'ye yazma yetkisi **sadece** bu job'da. |
| `:45` | `if: github.event_name == 'push'` | PR'da GHCR'ye giriş yapılmaz (gönderim yok). |
| `:53` | `id: meta` | Sonraki adım `steps.meta.outputs.tags` ile bu adımın çıktısını okur. **Aynı `id` iki kez kullanılamaz.** |
| `:59-61` | `tags: \|` | `\|` blok metindir: içindeki `#` yorum **değil**, metnin parçası sayılır. Yorumlar bloğun dışına yazılır (`:57-58`). |
| `:67` | `push: ${{ github.event_name == 'push' }}` | PR'da `false` (sadece derle), `main`'de `true` (derle + gönder). |
| `:73` | `if: github.event_name == 'push'` | Grafik yalnızca `main`'i temsil etsin. |
| `:92` | `directory: ${{ github.workspace }}/trendyol` | Göreli yol action içinde iki kez ekleniyordu (`trendyol/trendyol`); mutlak yolla çözüldü. |

### 3.2 `.github/dependabot.yml`
| Satır | Ne yapıyor |
|---|---|
| `:3-10` | Maven: haftalık; minor+patch güncellemeleri **tek PR**'da toplanır (gürültü azalır). Major sürümler ayrı PR gelir → ayrı karar. |
| `:12-15` | GitHub Actions: `checkout@v7` gibi action sürümlerini günceller. |
| `:17-25` | Docker: temel image'lar. Java ana sürüm atlaması (`semver-major`) ve `maven` derleme image'ı **bilinçli olarak** yok sayılır: Java 21 bir karardır. |

### 3.3 `trendyol/pom.xml` — Surefire ayarı
```xml
<argLine/>                                   <!-- :41 boş başlangıç değeri -->
<!-- maven-dependency-plugin: properties goal'u → her bağımlılığın jar yolunu özellik yapar -->
<argLine>@{argLine} -javaagent:${org.mockito:mockito-core:jar} -Xshare:off</argLine>  <!-- :263 -->
```
- **Sorun:** JDK 21+, çalışma anında kendini JVM'e bağlayan ajanlara uyarı veriyor (JEP 451); Mockito tam bunu yapıyordu.
- **Çözüm:** Mockito'yu testler başlarken resmi yoldan `-javaagent` ile yüklemek. Jar'ın yolunu `dependency:properties` üretir.
- `@{...}` **geç değiştirme**dir: değer, Surefire testleri başlatırken okunur (başka eklentilerin eklediği ayarlar kaybolmaz). `${...}` ise POM okunurken hemen yerine konur.
- `-Xshare:off`: Ajan eklenince JVM'in verdiği CDS ("Sharing is only supported…") uyarısını kapatır.
- `<!--suppress UnresolvedMavenProperty -->`: IntelliJ özelliği derleme sırasında üretildiği için göremiyor; bu yorum yanlış alarmı susturur.

---

## 4. Akış (bir değişikliğin yolculuğu)

```text
[bilgisayar]  git switch -c fix/x  →  kod  →  ./mvnw verify  →  git commit  →  git push -u origin fix/x
                                                                                   │
[GitHub]      PR aç ──► CI: "Derle ve test et" ✅ ──► "Docker image" (derle, gönderme) ✅
                         │                                   │
                         └── biri ❌ ise merge kilitli ◄──────┘
              Squash and merge ──► main'e push ──► CI yeniden:
                                     test ✅ → image derle + GHCR'ye gönder (latest, sha-xxxx)
                                     dependency-graph → GitHub'a kütüphane listesi
                                     (auto-delete: fix/x dalı GitHub'dan silinir)
[bilgisayar]  git switch main → git pull → git fetch --prune → git branch -D fix/x
```

**Sıra önemli:** Önce GitHub'da merge, sonra `pull`. Eski `main`'den dal açarsan conflict çıkar.

---

## 5. Alternatifler ve sektör
| Konu | Bizim seçim | Alternatifler | Not |
|---|---|---|---|
| CI aracı | GitHub Actions | GitLab CI, Jenkins, CircleCI | Kod GitHub'daysa en az kurulum isteyen seçenek. |
| Registry | GHCR | Docker Hub, AWS ECR, Google Artifact Registry | `GITHUB_TOKEN` ile secret'sız giriş. |
| Bağımlılık güncelleme | Dependabot | Renovate | Renovate daha esnek, Dependabot GitHub'a gömülü. |
| Merge yöntemi | Squash | Merge commit, rebase | Squash: temiz geçmiş, PR başına tek commit. |
| Canlıya alma | Yok (ertelendi) | Render/Railway, VM + `docker compose pull`, Kubernetes | Sunucu + canlı DB + secret'lar + alan adı gerekir. |

---

## 6. Güvenlik ve riskler
- **Secret'lar asla repoda değil:** `.env` gitignore'da, `.env.example` yalnızca yer tutucu içerir. Bir sır bir kez commit'lenirse silmek yetmez; **anahtar yenilenir** (geçmişte kalır).
- **En az yetki:** Ele geçirilen bir adım yalnızca kendi job'unun yetkisini kullanabilir.
- **Repo public:** Kod ve image herkese açık; bu yüzden içlerinde hiçbir sır olmamalı (Dockerfile'da da).
- **CI kilit değildir, ruleset kilittir:** Ruleset gelmeden önce bozuk bir workflow check bitmeden merge edildi (PR #2). Required status check'ler bunu engeller.
- **Kontrol eden bir insan yok (onay sayısı 0):** Tek geliştirici için makul; takımda en az 1 onay olur.

---

## 7. Ertelenenler / eksikler (öneri)
- **Continuous Deployment:** Sunucu seçimi + `image` sonrası otomatik deploy job'u.
- **Docker build cache** (`cache-from/to: type=gha`): Maven Central'dan 429 (çok fazla istek) hatası tekrarlarsa.
- **README CI rozeti (badge).**
- `ci.yml:92` satır sonunda eski bir yorum kalıntısı var (zararsız).
- Spring Boot 4.2 / jjwt 0.13 gibi büyük güncellemeler: Dependabot önerdiğinde ayrı karar.

---

## 8. Yaşanan hatalar ve dersleri
| Belirti | Sebep | Ders |
|---|---|---|
| `Permission denied: ./mvnw` | Dosya `100644` (çalıştırılamaz) | `git update-index --chmod=+x trendyol/mvnw` |
| `Unknown tag type attribute: sha # …` | `tags: \|` bloğuna yorum yazıldı | Blok metinde `#` metnin parçasıdır |
| `identifier 'meta' may not be used more than once` | Adım iki kez yapıştırıldı | Config için dosyanın **tamamını** değiştir, sonra doğrula |
| PR #3 conflict | Eski daldan yeni dal açıldı | Her yeni dal güncel `main`'den açılır |
| `429 Too Many Requests` | Maven Central hız sınırı | Geçici: **Re-run failed jobs** |
| Dependency submission `exit code -1` | Yol iki kez eklendi | Mutlak yol: `${{ github.workspace }}/trendyol` |
| 18 Dependabot alert (4 kritik) | Eski Tomcat/Jackson (geçişli) | Spring Boot parent 4.1.1 → 4.1.3: hepsi kapandı |
| GH013 push reddi | Ruleset doğrudan push'u yasakladı | Beklenen davranış: her şey PR'dan geçer |
| "Requires approval… last pusher" | Ruleset'te "son push'u başkası onaylasın" açıktı | Tek geliştirici için kapatıldı |
| Squash sonrası eksik değişiklik | Commit, merge'den **sonra** push edildi | Merge, PR'ın o anki halini alır |

---

## 9. Mülakat soruları
1. CI ile Continuous Delivery ve Continuous Deployment arasındaki fark nedir?
2. Neden her workflow'u `permissions: contents: read` ile başlatırsın?
3. `GITHUB_TOKEN` ile kişisel erişim token'ı (PAT) arasındaki fark nedir?
4. Required status check olmadan CI tek başına neden yetmez?
5. Squash, merge commit ve rebase merge arasındaki fark nedir?
6. Doğrudan (direct) ve geçişli (transitive) bağımlılık nedir? Geçişli bir CVE'yi nasıl kapatırsın?

---

## 10. Kendini sına
1. PR'da Docker image derleniyor ama GHCR'ye gönderilmiyor. Hangi satır bunu sağlar ve neden böyle?
2. `test` job'u kırmızı olursa `image` job'una ne olur?
3. `sha-xxxx` etiketi varken neden `latest` de var?
4. Secret scanning `.env`'deki kendi uydurduğun JWT anahtarını yakalar mı?
5. Squash merge'den sonra `git branch -d` neden reddeder?

---

## 11. Alıştırma
**Tahmin et, sonra dene (PR'ı merge etmeden kapat):**
1. Güncel `main`'den `deneme/kirmizi-ci` dalı aç.
2. Herhangi bir testte bir `assertThat` beklentisini bilerek bozun, commit + push edin, PR açın.
3. **Önce yazılı tahmin edin:** Hangi check kırmızı olur? "Docker image" çalışır mı? Merge butonu ne durumda olur?
4. Gözlemleyin; PR'ı **Close** ile kapatın, dalı silin (`git push origin --delete deneme/kirmizi-ci`, `git branch -D deneme/kirmizi-ci`).

---

## 12. Kendi cümlelerinle
**4–5 cümleyle** özetleyin: *"Bir hata düzeltmesi bilgisayarımdan çıkıp `ghcr.io`'da yeni bir image olana kadar hangi adımlardan geçer ve bu yolda `main`'i bozuk koddan koruyan şeyler nelerdir?"*

---

## Cevaplar

**Kendini sına**
1. `ci.yml:67` → `push: ${{ github.event_name == 'push' }}`. PR'da `false`. Amaç Dockerfile'ın hâlâ derlendiğini kanıtlamak; henüz onaylanmamış kodu depoya göndermemek.
2. Hiç başlamaz (`needs: test`, `ci.yml:34`). Check "skipped" görünür ve required olduğu için merge kilitli kalır.
3. `latest` her zaman en güncel `main`'i gösterir (kolay kullanım). `sha-xxxx` değişmez; bir sürüm bozuk çıkarsa belirli bir commit'in image'ına geri dönmeyi sağlar.
4. Hayır. Yalnızca bilinen sağlayıcı kalıplarını tanır. Zaten `.env` commit'lenmez (gitignore).
5. Squash, dalın commit'lerini değil, yepyeni bir commit'i `main`'e ekler. Git hash'leri eşleştiremez, dalı "birleşmemiş" sanır → `-D` gerekir.

**Alıştırma**
"Derle ve test et" ❌ olur. "Docker image" `needs: test` yüzünden **skipped** olur. Required check'ler geçmediği için **Squash and merge** butonu kilitli kalır.