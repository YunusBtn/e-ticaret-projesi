package com.yunus.service;

import com.yunus.entity.User;
import com.yunus.entity.UserIdentity;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.repository.UserIdentityRepository;
import com.yunus.repository.UserRepository;
import com.yunus.util.EmailNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class OAuth2AccountService {

    private static final int USERNAME_MIN = 3;
    private static final int USERNAME_BASE_MAX = 45;

    private final UserRepository userRepository;
    private final UserIdentityRepository userIdentityRepository;

    @Transactional
    public User findOrCreateUser(OidcUser oidcUser) {
        String issuer = oidcUser.getIssuer().toString();
        String subject = oidcUser.getSubject();

        Optional<UserIdentity> existing = userIdentityRepository.findByIssuerAndSubject(issuer, subject);
        if (existing.isPresent()) {
            User user = existing.get().getUser();
            if (user.getDeletedAt() != null) {
                throw new BusinessException(ErrorType.OAUTH2_ACCOUNT_DISABLED);
            }
            return user;
        }

        if (!Boolean.TRUE.equals(oidcUser.getEmailVerified())) {
            throw new BusinessException(ErrorType.OAUTH2_EMAIL_NOT_VERIFIED);
        }

        String email = EmailNormalizer.normalize(oidcUser.getEmail());

        if (userRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorType.OAUTH2_EMAIL_ALREADY_REGISTERED);
        }

        User user = userRepository.save(User.builder()
                .username(generateUniqueUsername(email))
                .email(email)
                .password(null)
                .role(Role.USER)
                .build());

        userIdentityRepository.save(UserIdentity.builder()
                .user(user)
                .issuer(issuer)
                .subject(subject)
                .build());

        log.info("Google ile yeni kullanıcı oluşturuldu: userId={}", user.getId());
        return user;
    }


    private String generateUniqueUsername(String email) {
        String base = email.substring(0, email.indexOf('@'));
        base = base.replaceAll("[^a-z0-9._-]", "");
        if (base.length() < USERNAME_MIN) {
            base = "kullanici";
        }
        if (base.length() > USERNAME_BASE_MAX) {
            base = base.substring(0, USERNAME_BASE_MAX);
        }

        String candidate = base;
        int suffix = 2;
        while (userRepository.existsByUsername(candidate)) {
            candidate = base + suffix++;
        }
        return candidate;
    }
}