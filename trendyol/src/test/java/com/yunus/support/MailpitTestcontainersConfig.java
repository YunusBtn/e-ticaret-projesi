package com.yunus.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/** Testlerde sahte e-posta kutusu: e-postalar gerçekten SMTP ile gider, testler onları Mailpit'in adresinden okur. */
@TestConfiguration(proxyBeanMethods = false)
public class MailpitTestcontainersConfig {

    // compose.yaml'daki sürümle aynı olmalı
    private static final DockerImageName MAILPIT_IMAGE = DockerImageName.parse("axllent/mailpit:v1.35.1");

    private static final int SMTP_PORT = 1025;
    private static final int WEB_PORT = 8025;

    @Bean
    GenericContainer<?> mailpit() {
        return new GenericContainer<>(MAILPIT_IMAGE)
                .withExposedPorts(SMTP_PORT, WEB_PORT)
                .waitingFor(Wait.forHttp("/readyz").forPort(WEB_PORT));
    }

    // @ServiceConnection e-posta sunucusunu tanımıyor, adresi biz veriyoruz.
    // Container her açılışta rastgele port alır, o yüzden properties dosyasına yazılamaz
    @Bean
    DynamicPropertyRegistrar mailpitProperties(GenericContainer<?> mailpit) {
        return registry -> {
            registry.add("spring.mail.host", mailpit::getHost);
            registry.add("spring.mail.port", () -> mailpit.getMappedPort(SMTP_PORT));
            registry.add("test.mailpit.url",
                    () -> "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(WEB_PORT));
        };
    }
}