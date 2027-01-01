package com.yunus.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * NE İŞE YARAR? Uygulamanın herhangi bir yerinde fırlatılan hatayı yakalar, doğru HTTP koduyla ve hep aynı JSON
 * biçiminde cevaba çevirir.
 * <p>
 * HANGİ SORUN? Bu sınıf olmasaydı her controller kendi try/catch'ini yazardı, hata cevapları birbirinden farklı olurdu.
 * <p>
 * BAĞLANTILARI: Servisler BusinessException fırlatır -> burası ErrorType'taki kodu ve mesajı döner.
 * Güvenlik hataları controller'a hiç ulaşmaz; onları RestAuthenticationEntryPoint (401) ve RestAccessDeniedHandler (403)
 * buraya yönlendirir.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {


    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException ex, HttpServletRequest request) {
        return buildResponse(ex.getErrorType().getStatus(), ex.getMessage(), request);
    }

    // Beklemediğimiz her şey buraya düşer. Ayrıntı sadece log'a yazılır: kullanıcıya göstermek iç yapıyı açığa çıkarırdı
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex, HttpServletRequest request) {
        log.error("Beklenmeyen hata oluştu: {}", request.getRequestURI(), ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, ErrorType.INTERNAL_ERROR.getMessage(), request);
    }


    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return buildResponse(ErrorType.VALIDATION_ERROR.getStatus(), "Geçersiz parametre değeri : " + ex.getName(), request);

    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleAuthenticationRequired(HttpServletRequest request, AuthenticationException ex) {

        return buildResponse(ErrorType.AUTHENTICATION_REQUIRED.getStatus(),
                ErrorType.AUTHENTICATION_REQUIRED.getMessage(), request);
    }


    // ConcurrencyFailureException, hem @Version çakışmasının hem deadlock/kilit hatalarının ortak üst sınıfı
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<ErrorResponse> handleConcurrencyFailure(ConcurrencyFailureException ex, HttpServletRequest request) {
        log.warn("Eşzamanlı güncelleme hatası {} {}", request.getMethod(), ex.getMessage());
        return buildResponse(ErrorType.CONCURRENT_UPDATE.getStatus(), ErrorType.CONCURRENT_UPDATE.getMessage(), request);
    }

    @ExceptionHandler({BadCredentialsException.class, UsernameNotFoundException.class})
    public ResponseEntity<ErrorResponse> handleAuthFailure(Exception ex, HttpServletRequest request) {

        log.info("Giriş Denemesi Başarısız : {} - {}", request.getRequestURI(), ex.getMessage());
        return buildResponse(ErrorType.INVALID_CREDENTIALS.getStatus(), ErrorType.INVALID_CREDENTIALS.getMessage(), request);
    }


    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex, HttpServletRequest request) {
        return buildResponse(ErrorType.NOT_FOUND.getStatus(), ErrorType.NOT_FOUND.getMessage(), request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> handleMalformedRequest(Exception ex, HttpServletRequest request) {
        return buildResponse(ErrorType.MALFORMED_REQUEST.getStatus(), ErrorType.MALFORMED_REQUEST.getMessage(), request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        return buildResponse(ErrorType.METHOD_NOT_ALLOWED.getStatus(), ErrorType.METHOD_NOT_ALLOWED.getMessage(), request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return buildResponse(ErrorType.UNSUPPORTED_MEDIA_TYPE.getStatus(), ErrorType.UNSUPPORTED_MEDIA_TYPE.getMessage(), request);
    }


    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {

        String user = request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "anonim";
        log.warn("Yetkisiz erişim denemesi: {} {} - kullanıcı: {}", request.getMethod(), request.getRequestURI(), user);
        return buildResponse(ErrorType.ACCESS_DENIED.getStatus(), ErrorType.ACCESS_DENIED.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationErrors(MethodArgumentNotValidException ex, HttpServletRequest request) {

        Map<String, String> fieldErrors = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {

            fieldErrors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        ErrorResponse error = ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(HttpStatus.BAD_REQUEST.value())
                .error(HttpStatus.BAD_REQUEST.getReasonPhrase())
                .message("Doğrulama Hatası : İstekteki verilerde hata var. Lütfen kontrol edin.")
                .path(request.getRequestURI())
                .fieldErrors(fieldErrors)
                .build();
        return toJson(HttpStatus.BAD_REQUEST, error);
    }


    private ResponseEntity<ErrorResponse> buildResponse(HttpStatus status, String message, HttpServletRequest request) {
        ErrorResponse error = ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(status.value())
                .error(status.getReasonPhrase())
                .message(message)
                .path(request.getRequestURI())
                .build();
        return toJson(status, error);
    }

    // contentType neden elle yazılıyor? Tarayıcı "bana HTML ver" der (Accept: text/html). Biz türü belirtmezsek Spring
    // ErrorResponse'u HTML'e çevirmeye çalışır, yapamaz ve asıl hata (401, 404...) 500'e dönüşür.
    // Belirtince pazarlık yapılmaz: hata cevabı kim isterse istesin JSON'dur
    private static ResponseEntity<ErrorResponse> toJson(HttpStatus status, ErrorResponse error) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(error);
    }
}