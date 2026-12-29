package com.yunus.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Locale;
import java.util.Map;

/**
 * NE İŞE YARAR? HTML şablonunu değerlerle doldurur ve e-postayı SMTP sunucusuna verir.
 * <p>
 * HANGİ SORUN? E-posta gönderme ayrıntıları (HTML, gönderen adresi) her yerde tekrar yazılmasın.
 * Siparişi, kuyruğu, mesajı bilmez; bu yüzden başka e-postalar da (ör. şifre belirleme) onu kullanabilir.
 * <p>
 * BAĞLANTILARI: EmailConsumer çağırır -> şablon: resources/templates -> geliştirmede Mailpit, canlıda gerçek sunucu.
 */
@Service
public class EmailService {

    private static final Locale TURKCE = Locale.forLanguageTag("tr-TR");
    private static final String GONDEREN_ADI = "Trendyol";

    private final JavaMailSender mailSender;          // spring.mail.* ayarlarını görünce Spring Boot oluşturur
    private final ITemplateEngine templateEngine;     // Thymeleaf: şablondaki ${...} yerlerini doldurur
    private final String from;

    public EmailService(JavaMailSender mailSender, ITemplateEngine templateEngine,
                        @Value("${app.mail.from}") String from) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.from = from;
    }

    /**
     * Sunucu e-postayı kabul edince döner. Kabul etmezse ya da ulaşılamazsa MailException fırlatır:
     * burada yakalamıyoruz, çünkü çağıranın "gitmedi" bilgisine ihtiyacı var (consumer onunla tekrar deniyor).
     *
     * @param template templates klasörüne göre şablon adı, uzantısız (ör. "email/order")
     */
    public void send(String to, String subject, String template, Map<String, Object> values) {
        String html = templateEngine.process(template, new Context(TURKCE, values));

        mailSender.send(mimeMessage -> {
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage);
            helper.setFrom(from, GONDEREN_ADI);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);   // true: bu metin HTML. Unutulursa müşteri HTML etiketlerini düz yazı olarak görür
        });
    }
}