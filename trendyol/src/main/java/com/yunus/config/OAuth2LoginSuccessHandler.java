package com.yunus.config;

import com.yunus.entity.User;
import com.yunus.exception.BusinessException;
import com.yunus.service.OAuth2AccountService;
import com.yunus.service.OAuth2ExchangeCodeService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Component
@RequiredArgsConstructor
@Slf4j
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final OAuth2AccountService accountService;
    private final OAuth2ExchangeCodeService exchangeCodeService;


    @Value("${app.oauth2.redirect-uri}")
    private String redirectUri;

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) throws IOException {


        OidcUser oidcUser = (OidcUser) authentication.getPrincipal();

        String target;
        try {
            User user = accountService.findOrCreateUser(oidcUser);
            String code = exchangeCodeService.issue(user.getId());

            target = UriComponentsBuilder.fromUriString(redirectUri)
                    .queryParam("code", code)
                    .build()
                    .toUriString();
        } catch (BusinessException e) {
            log.warn("Google girişi reddedildi {}", e.getErrorType());
            target = UriComponentsBuilder.fromUriString(redirectUri)
                    .queryParam("error", e.getErrorType().name())
                    .build()
                    .toUriString();
        }

        response.sendRedirect(target);


    }
}
