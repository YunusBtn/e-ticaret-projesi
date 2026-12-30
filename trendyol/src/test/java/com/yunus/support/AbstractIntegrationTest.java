package com.yunus.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest //not slice //not mock
@ActiveProfiles("test")
@Import({PostgreTestcontainersConfig.class,
        RedisTestcontainersConfig.class,
        RabbitTestcontainersConfig.class,
        MailpitTestcontainersConfig.class,
        KafkaTestcontainersConfig.class})
public abstract class AbstractIntegrationTest {

}
