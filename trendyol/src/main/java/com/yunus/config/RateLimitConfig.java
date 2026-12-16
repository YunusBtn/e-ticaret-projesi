package com.yunus.config;

import com.yunus.service.RateLimitService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration(proxyBeanMethods = false)
public class RateLimitConfig {

    @Bean
    FilterRegistrationBean<RateLimitFilter> authRateLimitFilter(
            StringRedisTemplate redisTemplate,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
            @Value("${app.rate-limit.auth.max-requests}") int maxRequests,
            @Value("${app.rate-limit.auth.window-seconds}") long windowSeconds) {

        RateLimitService service = new RateLimitService(redisTemplate, "rate:auth:", maxRequests, windowSeconds);

        FilterRegistrationBean<RateLimitFilter> kayit = new FilterRegistrationBean<>(new RateLimitFilter(service, resolver));
        kayit.addUrlPatterns("/api/auth/*");
        kayit.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        kayit.setName("authRateLimitFilter");
        return kayit;
    }
}