package com.htv.identity.infrastructure.security;

import com.htv.identity.application.AuthPolicy;
import com.htv.identity.application.MfaSettings;
import com.htv.identity.application.port.MfaChallengeStore;
import com.htv.identity.application.port.LoginAttemptLimiter;
import com.htv.identity.application.port.PasswordHasher;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Nối các cổng (port) của tầng application với cài đặt: khóa ký, JWT, băm mật khẩu, giới hạn đăng nhập. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfiguration {

    @Bean
    SigningKeys signingKeys(AuthProperties properties) {
        AuthProperties.Jwt jwt = properties.getJwt();
        if (jwt.getIssuer() == null || jwt.getIssuer().isBlank()) {
            throw new IllegalStateException("htv.identity.jwt.issuer is required");
        }
        return SigningKeys.load(jwt.getKeysLocation(), jwt.isEphemeralKey());
    }

    /** Một bean, hai vai: phát JWT ({@code AccessTokenIssuer}) và công bố JWKS ({@code PublicKeySet}). */
    @Bean
    JwtService jwtService(SigningKeys keys, AuthProperties properties, Clock clock) {
        return new JwtService(keys, properties.getJwt(), clock);
    }

    @Bean
    AuthPolicy authPolicy(AuthProperties properties) {
        return new AuthPolicy(properties.getJwt().getSessionTtl());
    }

    @Bean
    MfaSettings mfaSettings(AuthProperties properties) {
        AuthProperties.Mfa m = properties.getMfa();
        return new MfaSettings(m.isEnabled(), m.getIssuerName(), m.getChallengeTtl(), m.getMaxAttempts(),
                m.getEnrollmentTtl(), m.getRecoveryCodeCount());
    }

    /**
     * Một bean, hai vai: mã hóa secret TOTP và băm mã khôi phục. MFA tắt thì dùng khóa tạm trong bộ nhớ (không bao giờ
     * được dùng: mọi API MFA bị chặn trước đó), để không bắt người không dùng MFA phải tạo file khóa.
     */
    @Bean
    MfaCrypto mfaCrypto(AuthProperties properties) {
        AuthProperties.Mfa m = properties.getMfa();
        return new MfaCrypto(m.isEnabled() ? MfaKeys.load(m.getKeysLocation(), m.isEphemeralKeys())
                : MfaKeys.load(null, true));
    }

    @Bean
    MfaChallengeStore mfaChallengeStore(StringRedisTemplate redis) {
        return new RedisMfaChallengeStore(redis);
    }

    @Bean
    PasswordHasher passwordHasher() {
        return new BcryptPasswordHasher(new BCryptPasswordEncoder());
    }

    @Bean
    LoginAttemptLimiter loginAttemptLimiter(StringRedisTemplate redis, AuthProperties properties) {
        return new RedisLoginAttemptLimiter(redis, properties.getLogin());
    }

    /**
     * Identity kiểm JWT của chính nó bằng khóa công khai trong bộ nhớ (không gọi HTTP vào mình).
     * Có bean này thì security-starter bật kiểm JWT cho mọi đường dẫn không công khai.
     */
    @Bean
    JwtDecoder jwtDecoder(SigningKeys keys, AuthProperties properties) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.ES256,
                new ImmutableJWKSet<>(keys.publicKeys())));
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        String audience = properties.getJwt().getAudience();
        OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>("aud",
                aud -> aud != null && aud.contains(audience));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.getJwt().getIssuer()), audienceValidator));
        return decoder;
    }
}
