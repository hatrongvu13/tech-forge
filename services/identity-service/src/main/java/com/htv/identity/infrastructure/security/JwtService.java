package com.htv.identity.infrastructure.security;

import com.htv.identity.application.port.AccessTokenIssuer;
import com.htv.identity.application.port.PublicKeySet;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Ký JWT truy cập (ES256) và công bố JWKS. JWT chỉ có {@code sub, sid, amr, iss, aud, iat, exp, jti}:
 * không có quyền, không có thông tin cá nhân.
 */
class JwtService implements AccessTokenIssuer, PublicKeySet {

    private final SigningKeys keys;
    private final AuthProperties.Jwt properties;
    private final Clock clock;
    private final ECDSASigner signer;

    JwtService(SigningKeys keys, AuthProperties.Jwt properties, Clock clock) {
        this.keys = keys;
        this.properties = properties;
        this.clock = clock;
        try {
            this.signer = new ECDSASigner(keys.signingKey());
        } catch (JOSEException e) {
            throw new IllegalStateException("Invalid signing key", e);
        }
    }

    @Override
    public IssuedAccessToken issue(UUID userId, UUID sessionId, String amr) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.getAccessTtl());
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(properties.getIssuer())
                .audience(List.of(properties.getAudience()))
                .subject(userId.toString())
                .claim("sid", sessionId.toString())
                .claim("amr", List.of(amr.split(" ")))
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .keyID(keys.signingKey().getKeyID()).build(), claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot sign the JWT", e);
        }
        return new IssuedAccessToken(jwt.serialize(), expiresAt);
    }

    @Override
    public String toJson() {
        return keys.publicKeys().toString();
    }
}
