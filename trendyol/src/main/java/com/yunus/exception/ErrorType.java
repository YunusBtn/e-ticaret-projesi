package com.yunus.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * NE İŞE YARAR? Uygulamanın bilerek verdiği hataların listesi: her birinin kullanıcıya görünen mesajı ve HTTP kodu.
 * <p>
 * HANGİ SORUN? Mesajlar ve kodlar servislere dağılmasın, aynı hata her yerde aynı cevabı versin.
 * <p>
 * BAĞLANTILARI: Servisler BusinessException(ErrorType...) fırlatır -> GlobalExceptionHandler buradaki kodu ve mesajı döner.
 */
@Getter
public enum ErrorType {

    NOT_FOUND("Kayıt bulunamadı", HttpStatus.NOT_FOUND),
    DUPLICATE_ENTRY("Kayıt zaten mevcut", HttpStatus.CONFLICT),
    INSUFFICIENT_STOCK("Yetersiz stok", HttpStatus.CONFLICT),
    INVALID_PAYMENT("Geçersiz ödeme", HttpStatus.BAD_REQUEST),
    VALIDATION_ERROR("Geçersiz veri", HttpStatus.BAD_REQUEST),
    INTERNAL_ERROR("Beklenmeyen bir hata oluştu", HttpStatus.INTERNAL_SERVER_ERROR),
    INVALID_CREDENTIALS("Kullanıcı adı veya şifre hatalı", HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED("Bu işlem için yetkiniz yok", HttpStatus.FORBIDDEN),
    LAST_ADMIN_PROTECTED("Sistemdeki son yönetici silinemez veya yetkisi düşürülemez", HttpStatus.CONFLICT),
    CONCURRENT_UPDATE("Kayıt başka bir işlem tarafından değiştirildi, lütfen tekrar deneyin", HttpStatus.CONFLICT),
    INVALID_STATUS_TRANSITION("Sipariş durumu bu şekilde değiştirilemez", HttpStatus.CONFLICT),
    USER_HAS_ACTIVE_ORDERS("Kullanıcı aktif siparişlerine sahip olduğu için silinemez", HttpStatus.CONFLICT),
    AUTHENTICATION_REQUIRED("Kimlik doğrulaması gerekli veya oturum süresi doldu", HttpStatus.UNAUTHORIZED),
    MALFORMED_REQUEST("İstek okunamadı, lütfen geçerli bir istek gönderin", HttpStatus.BAD_REQUEST),
    METHOD_NOT_ALLOWED("Bu adres için bu HTTP metodu desteklenmiyor", HttpStatus.METHOD_NOT_ALLOWED),
    UNSUPPORTED_MEDIA_TYPE("Desteklenmeyen içerik türü, JSON gönderin", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    TOO_MANY_REQUESTS("Çok fazla istek, lütfen daha sonra tekrar deneyin", HttpStatus.TOO_MANY_REQUESTS),
    OAUTH2_EMAIL_ALREADY_REGISTERED("Bu e-posta adresiyle kayıtlı bir hesap var. Lütfen şifrenizle giriş yapın", HttpStatus.CONFLICT),
    OAUTH2_EMAIL_NOT_VERIFIED("Google hesabınızın e-posta adresi doğrulanmamış", HttpStatus.FORBIDDEN),
    OAUTH2_ACCOUNT_DISABLED("Bu Google hesabına bağlı kullanıcı hesabı kapatılmış", HttpStatus.FORBIDDEN),
    OAUTH2_INVALID_CODE("Giriş kodu geçersiz veya süresi dolmuş, lütfen tekrar giriş yapın", HttpStatus.UNAUTHORIZED),
    CURRENT_PASSWORD_INVALID("Mevcut şifre hatalı veya girilmedi", HttpStatus.BAD_REQUEST),
    // Google ile açılan hesap şifre değiştirmek isterse. 409: istek doğru yazılmış ama hesabın durumu buna uygun değil
    PASSWORD_NOT_SET("Bu hesapta şifre tanımlı değil, Google ile giriş yapın", HttpStatus.CONFLICT),
    SERVICE_UNAVAILABLE("Servis geçici olarak kullanılamıyor, lütfen daha sonra tekrar deneyin", HttpStatus.SERVICE_UNAVAILABLE),
    IDEMPOTENCY_KEY_REUSED("Bu Idempotency-Key farklı içerikli bir istekte kullanılmış", HttpStatus.UNPROCESSABLE_CONTENT);



    private final String message;      // kullanıcıya görünen metin
    private final HttpStatus status;   // cevabın HTTP kodu

    ErrorType(String message, HttpStatus status) {
        this.message = message;
        this.status = status;
    }
}