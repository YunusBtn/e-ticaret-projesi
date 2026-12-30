package com.yunus.support;

import com.yunus.entity.User;
import com.yunus.enums.Role;
import com.yunus.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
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
    @DisplayName("Flyway V1–V14 boş veritabanına sorunsuz uygulandı")
    void flywayMigrationlariUygulandi() {
        Integer basarili = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                Integer.class);
        assertThat(basarili).isEqualTo(14);

        String sonSurum = jdbcTemplate.queryForObject(
                "SELECT max(version::int)::text FROM trendyol.flyway_schema_history WHERE success = true AND type = 'SQL'",
                String.class);
        assertThat(sonSurum).isEqualTo("14");

        Integer semaSatiri = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.flyway_schema_history WHERE type = 'SCHEMA'",
                Integer.class);
        assertThat(semaSatiri).isEqualTo(1);
    }

    @Test
    @DisplayName("V7, V8, V10 ve V14: performans index'leri oluştu")
    void performansIndexleriOlustu() {
        // pg_indexes: PostgreSQL'in, var olan index'leri listeleyen hazır görünümü (view)
        List<String> indexler = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'trendyol'",
                String.class);

        assertThat(indexler).contains(
                "idx_orders_user_id_created_at",
                "idx_order_items_order_id",
                "idx_notifications_user_id_created_at",
                "idx_orders_pending_created_at",
                "idx_outbox_events_unpublished",
                "idx_outbox_events_kafka_unpublished");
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