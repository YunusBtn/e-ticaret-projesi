package com.yunus.support;

import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Veritabanı altyapısı (Testcontainers)")
class DatabaseMigrationTest extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    UserRepository userRepository;

    @Test
    @DisplayName("testler gerçekten PostgreSQL 18'e bağlanıyor")
    void postgres18eBaglanir() {
        String surum = jdbcTemplate.queryForObject("SHOW server_version", String.class);
        assertThat(surum).startsWith("18");
    }

    @Test
    @DisplayName("Flyway V1–V5 boş veritabanına sorunsuz uygulandı")
    void flywayMigrationlariUygulandi() {
        Integer basarili = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                Integer.class);
        assertThat(basarili).isEqualTo(5);


        String sonSurum = jdbcTemplate.queryForObject(
                "SELECT max(version::int)::text FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                String.class);
        assertThat(sonSurum).isEqualTo("5");

        Integer semaSatiri = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE type = 'SCHEMA'",
                Integer.class);
        assertThat(semaSatiri).isEqualTo(1);
    }
    @Test
    @DisplayName("Hibernate şema doğrulaması geçti ve AdminDataInitializer ilk yöneticiyi oluşturdu")
    void adminOlusturuldu() {
        Optional<User> admin = userRepository.findByUsername("test-admin");

        assertThat(admin).isPresent();
        assertThat(admin.get().getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.get().getDeletedAt()).isNull();
    }
}