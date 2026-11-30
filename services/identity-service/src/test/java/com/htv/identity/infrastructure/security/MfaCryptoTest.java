package com.htv.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.htv.identity.application.port.SecretCipher.Sealed;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

/** Mã hóa secret TOTP (AES-GCM), băm mã khôi phục (HMAC) và file khóa MFA. */
class MfaCryptoTest {

    private static String key(int fill) {
        byte[] b = new byte[32];
        java.util.Arrays.fill(b, (byte) fill);
        return Base64.getEncoder().encodeToString(b);
    }

    private static MfaKeys keys(String... kids) {
        StringBuilder enc = new StringBuilder();
        for (int i = 0; i < kids.length; i++) {
            enc.append(i == 0 ? "" : ",").append("{\"kid\":\"").append(kids[i]).append("\",\"key\":\"")
                    .append(key(kids[i].hashCode())).append("\"}");
        }
        return MfaKeys.parse("{\"encryptionKeys\":[" + enc + "],\"recoveryKey\":\"" + key(7) + "\"}");
    }

    private final byte[] secret = "0123456789abcdefghij".getBytes(StandardCharsets.US_ASCII);

    @Test
    void sealsAndOpensWithTheSameContextOnly() {
        MfaCrypto crypto = new MfaCrypto(keys("k1"));
        Sealed sealed = crypto.seal(secret, "user-a");

        assertThat(sealed.keyId()).isEqualTo("k1");
        assertThat(new String(sealed.ciphertext(), StandardCharsets.ISO_8859_1)).doesNotContain("0123456789");
        assertThat(crypto.open(sealed, "user-a")).isEqualTo(secret);
        // dán bản mã sang người khác: thất bại
        assertThatThrownBy(() -> crypto.open(sealed, "user-b")).isInstanceOf(IllegalStateException.class);
        // sửa một byte: thất bại
        byte[] tampered = sealed.ciphertext();
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(() -> crypto.open(new Sealed("k1", tampered), "user-a")).isInstanceOf(IllegalStateException.class);
        // cùng nội dung, hai lần mã hóa khác nhau (IV ngẫu nhiên)
        assertThat(crypto.seal(secret, "user-a").ciphertext()).isNotEqualTo(sealed.ciphertext());
    }

    @Test
    void rotationEncryptsWithTheFirstKeyAndStillOpensOldSecrets() {
        Sealed old = new MfaCrypto(keys("k1")).seal(secret, "u");
        MfaCrypto rotated = new MfaCrypto(keys("k2", "k1"));
        assertThat(rotated.seal(secret, "u").keyId()).isEqualTo("k2");
        assertThat(rotated.open(old, "u")).isEqualTo(secret);
        assertThatThrownBy(() -> new MfaCrypto(keys("k3")).open(old, "u")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void recoveryHashesAreKeyedAndBoundToTheUser() {
        MfaCrypto crypto = new MfaCrypto(keys("k1"));
        UUID a = UUID.randomUUID();
        String h = crypto.hash(a, "ABCDEFGHJK");
        assertThat(h).hasSize(64).isEqualTo(crypto.hash(a, "ABCDEFGHJK"));
        assertThat(crypto.hash(UUID.randomUUID(), "ABCDEFGHJK")).isNotEqualTo(h);
        assertThat(h).doesNotContain("ABCDEFGHJK");
    }

    @Test
    void badKeyFilesFailFastAtStartup() {
        for (String bad : new String[] {"not json", "{}", "{\"encryptionKeys\":[],\"recoveryKey\":\"" + key(1) + "\"}",
                "{\"encryptionKeys\":[{\"kid\":\"a\",\"key\":\"c2hvcnQ=\"}],\"recoveryKey\":\"" + key(1) + "\"}",
                "{\"encryptionKeys\":[{\"kid\":\"a\",\"key\":\"" + key(1) + "\"}]}",
                "{\"encryptionKeys\":[{\"kid\":\"a\",\"key\":\"" + key(1) + "\"},{\"kid\":\"a\",\"key\":\"" + key(2)
                        + "\"}],\"recoveryKey\":\"" + key(1) + "\"}"}) {
            assertThatThrownBy(() -> MfaKeys.parse(bad)).as(bad).isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> MfaKeys.load(null, false)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("keys-location");
        String file = "{\"encryptionKeys\":[{\"kid\":\"f\",\"key\":\"" + key(3) + "\"}],\"recoveryKey\":\"" + key(4) + "\"}";
        assertThat(MfaKeys.load(new ByteArrayResource(file.getBytes(StandardCharsets.UTF_8)), false).currentKid()).isEqualTo("f");
    }
}
