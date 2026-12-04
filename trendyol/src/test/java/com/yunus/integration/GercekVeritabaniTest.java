package com.yunus.integration;

@DisplayName("Gerçek veritabanında kanıtlar (Testcontainers)")
class GercekVeritabaniTest extends AbstractIntegrationTest {

    @Autowired UserRepository userRepository;
    @Autowired UserService userService;
    @Autowired RefreshTokenService refreshTokenService;
    @Autowired JdbcTemplate jdbcTemplate;

    private User kullaniciKaydet() {
        String ek = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder()
                .username("it-" + ek)
                .email("it-" + ek + "@test.invalid")
                .password("onemsiz-hash")
                .role(Role.USER)
                .build());
    }

    private int aktifTokenSayisi(Long kullaniciId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM trendyol.refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, kullaniciId);
    }