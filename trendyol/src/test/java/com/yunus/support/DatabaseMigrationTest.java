package com.yunus.support;

import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;   // SQL'i doğrudan çalıştırmak için Spring'in yardımcısı

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

// AbstractIntegrationTest'ten miras: @SpringBootTest + test profili + PostgreSQL 18 container'ı.
// Bu sınıfın kendi Spring anotasyonu YOK, bağlam önbelleği bu yüzden paylaşılabiliyor.
@DisplayName("Veritabanı altyapısı (Testcontainers)")
class DatabaseMigrationTest extends AbstractIntegrationTest {

    // @Autowired: bağlamdaki GERÇEK bean'ler. Hiçbiri mock değil.
    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    UserRepository userRepository;

    @Test
    @DisplayName("testler gerçekten PostgreSQL 18'e bağlanıyor")
    void postgres18eBaglanir() {
        // SHOW server_version: PostgreSQL'in kendi sürümünü sorar (ör. "18.1 (Debian ...)")
        String surum = jdbcTemplate.queryForObject("SHOW server_version", String.class);
        assertThat(surum).startsWith("18");
    }

    @Test
    @DisplayName("Flyway V1–V5 boş veritabanına sorunsuz uygulandı")
    void flywayMigrationlariUygulandi() {
        // flyway_schema_history: Flyway'in kayıt tablosu. Yalnızca migration dosyalarını değil,
        // Flyway şemayı KENDİSİ oluşturduysa bunu da "version 0, type SCHEMA" satırı olarak yazar
        // (Testcontainers'ın veritabanı boş, trendyol şeması yok, Flyway onu oluşturuyor).
        // Bu yüzden yalnızca type = 'SQL' satırlarını, yani bizim V1–V5 dosyalarımızı sayıyoruz.
        Integer basarili = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                Integer.class);
        assertThat(basarili).isEqualTo(5);

        // En son uygulanan migration'ın sürümü 5 mi? (Şema satırı "0" olduğu için sonucu değiştirmez,
        // ama tutarlı olsun diye aynı filtreyi kullanıyoruz.)
        String sonSurum = jdbcTemplate.queryForObject(
                "SELECT max(version::int)::text FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                String.class);
        assertThat(sonSurum).isEqualTo("5");

        // Şemayı Flyway'in oluşturduğunu da açıkça doğruluyoruz: boş veritabanından başlandığının kanıtı.
        Integer semaSatiri = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE type = 'SCHEMA'",
                Integer.class);
        assertThat(semaSatiri).isEqualTo(1);
    }
    @Test
    @DisplayName("Hibernate şema doğrulaması geçti ve AdminDataInitializer ilk yöneticiyi oluşturdu")
    void adminOlusturuldu() {
        // Bu teste gelebildiysek iki şey zaten kanıtlanmış demektir:
        //   1) ddl-auto=validate: Hibernate her entity'yi Flyway'in kurduğu tablolarla karşılaştırdı;
        //      bir kolon eksik ya da tipi farklı olsaydı uygulama hiç açılmazdı.
        //   2) Uygulamanın tamamı (güvenlik, servisler, başlangıç bileşenleri) gerçek veritabanıyla açıldı.
        Optional<User> admin = userRepository.findByUsername("test-admin");

        assertThat(admin).isPresent();
        assertThat(admin.get().getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.get().getDeletedAt()).isNull();
    }
}