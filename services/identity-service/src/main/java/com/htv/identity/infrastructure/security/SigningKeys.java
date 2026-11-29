package com.htv.identity.infrastructure.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.io.Resource;

/** Nạp khóa ký (EC P-256). Khóa đầu tiên ký; mọi khóa đều được công bố ở dạng công khai. */
final class SigningKeys {

    private final ECKey signingKey;
    private final JWKSet publicKeys;

    private SigningKeys(ECKey signingKey, JWKSet publicKeys) {
        this.signingKey = signingKey;
        this.publicKeys = publicKeys;
    }

    ECKey signingKey() {
        return signingKey;
    }

    /** Chỉ phần công khai. */
    JWKSet publicKeys() {
        return publicKeys;
    }

    static SigningKeys load(Resource location, boolean ephemeral) {
        if (location != null) {
            return fromJwkSet(read(location));
        }
        if (ephemeral) {
            try {
                return fromJwkSet(new JWKSet(new ECKeyGenerator(Curve.P_256).keyIDFromThumbprint(true).generate()));
            } catch (JOSEException e) {
                throw new IllegalStateException("Cannot generate an ephemeral signing key", e);
            }
        }
        throw new IllegalStateException("No signing key: set htv.identity.jwt.keys-location to a JWKS file, "
                + "or htv.identity.jwt.ephemeral-key=true for local development only");
    }

    static SigningKeys fromJwkSet(JWKSet set) {
        List<JWK> publicOnly = new ArrayList<>();
        ECKey signer = null;
        for (JWK jwk : set.getKeys()) {
            if (!(jwk instanceof ECKey ec) || !Curve.P_256.equals(ec.getCurve())) {
                throw new IllegalStateException("Signing keys must be EC P-256");
            }
            if (ec.getKeyID() == null || ec.getKeyID().isBlank()) {
                throw new IllegalStateException("Every signing key needs a kid");
            }
            if (signer == null) {
                if (!ec.isPrivate()) {
                    throw new IllegalStateException("The first key must contain the private part (it signs)");
                }
                signer = ec;
            }
            publicOnly.add(ec.toPublicJWK());
        }
        if (signer == null) {
            throw new IllegalStateException("The JWKS file contains no key");
        }
        return new SigningKeys(signer, new JWKSet(publicOnly));
    }

    private static JWKSet read(Resource location) {
        try (InputStream in = location.getInputStream()) {
            return JWKSet.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | ParseException e) {
            throw new IllegalStateException("Cannot read the signing keys file " + location.getDescription(), e);
        }
    }
}
