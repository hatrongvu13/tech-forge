package com.htv.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.htv.identity.application.port.AccessTokenIssuer.IssuedAccessToken;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/** Kiểm phát và kiểm JWT thật bằng khóa tự sinh trong bộ nhớ. Không cần Docker. */
class JwtServiceTest {

    private static AuthProperties properties() {
        AuthProperties p = new AuthProperties();
        p.getJwt().setIssuer("https://identity.test");
        p.getJwt().setAudience("tech-forge-api");
        p.getJwt().setAccessTtl(Duration.ofMinutes(5));
        return p;
    }

    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();

    @Test
    void issuedJwtVerifiesAndCarriesOnlyIdentityClaims() {
        AuthProperties p = properties();
        SigningKeys keys = SigningKeys.load(null, true);
        JwtService service = new JwtService(keys, p.getJwt(), Clock.systemUTC());
        JwtDecoder decoder = new AuthConfiguration().jwtDecoder(keys, p);

        Jwt jwt = decoder.decode(service.issue(user, session, "pwd otp").value());

        assertThat(jwt.getSubject()).isEqualTo(user.toString());
        assertThat(jwt.getClaimAsStringList("amr")).containsExactly("pwd", "otp");
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(session.toString());
        assertThat(jwt.getIssuer().toString()).isEqualTo("https://identity.test");
        assertThat(jwt.getAudience()).containsExactly("tech-forge-api");
        assertThat(jwt.getClaims()).doesNotContainKeys("perms", "permissions", "roles", "scope");
    }

    @Test
    void jwksHasPublicPartOnly() {
        SigningKeys keys = SigningKeys.load(null, true);
        String json = new JwtService(keys, properties().getJwt(), Clock.systemUTC()).toJson();

        assertThat(json).contains("\"kid\"").contains("\"x\"").contains("\"y\"");
        assertThat(json).doesNotContain("\"d\"");
    }

    @Test
    void expiredJwtIsRejected() {
        AuthProperties p = properties();
        SigningKeys keys = SigningKeys.load(null, true);
        Clock past = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC);
        IssuedAccessToken old = new JwtService(keys, p.getJwt(), past).issue(user, session, "pwd");

        assertThatThrownBy(() -> new AuthConfiguration().jwtDecoder(keys, p).decode(old.value()))
                .isInstanceOf(org.springframework.security.oauth2.jwt.JwtException.class)
                .hasMessageContaining("xpired");
    }

    @Test
    void jwtFromAnotherKeyIsRejected() {
        AuthProperties p = properties();
        SigningKeys attacker = SigningKeys.load(null, true);
        SigningKeys real = SigningKeys.load(null, true);
        String forged = new JwtService(attacker, p.getJwt(), Clock.systemUTC()).issue(user, session, "pwd").value();

        assertThatThrownBy(() -> new AuthConfiguration().jwtDecoder(real, p).decode(forged))
                .isInstanceOf(org.springframework.security.oauth2.jwt.JwtException.class);
    }

    @Test
    void wrongAudienceIsRejected() {
        AuthProperties issuing = properties();
        issuing.getJwt().setAudience("another-api");
        SigningKeys keys = SigningKeys.load(null, true);
        String token = new JwtService(keys, issuing.getJwt(), Clock.systemUTC()).issue(user, session, "pwd").value();

        assertThatThrownBy(() -> new AuthConfiguration().jwtDecoder(keys, properties()).decode(token))
                .isInstanceOf(JwtValidationException.class);
    }

    @Test
    void wrongIssuerIsRejected() {
        AuthProperties issuing = properties();
        issuing.getJwt().setIssuer("https://evil.test");
        SigningKeys keys = SigningKeys.load(null, true);
        String token = new JwtService(keys, issuing.getJwt(), Clock.systemUTC()).issue(user, session, "pwd").value();

        assertThatThrownBy(() -> new AuthConfiguration().jwtDecoder(keys, properties()).decode(token))
                .isInstanceOf(JwtValidationException.class);
    }

    @Test
    void startupFailsWithoutAnyKeyConfiguration() {
        assertThatThrownBy(() -> SigningKeys.load(null, false)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No signing key");
    }
}
