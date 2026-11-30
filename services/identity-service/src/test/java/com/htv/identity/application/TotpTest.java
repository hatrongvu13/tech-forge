package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** TOTP theo vector chuẩn của RFC 6238 (phụ lục B), Base32 theo RFC 4648, và mã khôi phục. */
class TotpTest {

    private static final byte[] RFC_SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void matchesTheRfc6238TestVectors() {
        long[][] vectors = {{59, 94287082}, {1111111109, 7081804}, {1111111111, 14050471}, {1234567890, 89005924},
                {2000000000, 69279037}, {20000000000L, 65353130}};
        for (long[] v : vectors) {
            String expected = String.format("%08d", v[1]);
            assertThat(Totp.code(RFC_SECRET, Totp.stepOf(Instant.ofEpochSecond(v[0])), "HmacSHA1", 8))
                    .as("t=" + v[0]).isEqualTo(expected);
        }
        // 6 chữ số = 6 chữ số cuối của mã 8 chữ số
        assertThat(Totp.code(RFC_SECRET, Totp.stepOf(Instant.ofEpochSecond(59)))).isEqualTo("287082");
    }

    @Test
    void acceptsOneStepOfClockDriftAndNeverTheSameStepTwice() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        long step = Totp.stepOf(now);
        String previous = Totp.code(RFC_SECRET, step - 1);
        String current = Totp.code(RFC_SECRET, step);

        assertThat(Totp.match(RFC_SECRET, current, now, null)).isEqualTo(step);
        assertThat(Totp.match(RFC_SECRET, previous, now, null)).isEqualTo(step - 1);
        assertThat(Totp.match(RFC_SECRET, Totp.code(RFC_SECRET, step + 1), now, null)).isEqualTo(step + 1);
        assertThat(Totp.match(RFC_SECRET, Totp.code(RFC_SECRET, step - 2), now, null)).isEqualTo(Totp.NO_MATCH);
        // đã dùng bước hiện tại: mã đó và mã cũ hơn không dùng lại được
        assertThat(Totp.match(RFC_SECRET, current, now, step)).isEqualTo(Totp.NO_MATCH);
        assertThat(Totp.match(RFC_SECRET, previous, now, step)).isEqualTo(Totp.NO_MATCH);
        // dấu cách được bỏ qua, dạng khác bị từ chối
        assertThat(Totp.match(RFC_SECRET, current.substring(0, 3) + " " + current.substring(3), now, null)).isEqualTo(step);
        for (String bad : new String[] {null, "", "12345", "1234567", "abcdef", "12345a"}) {
            assertThat(Totp.match(RFC_SECRET, bad, now, null)).as(String.valueOf(bad)).isEqualTo(Totp.NO_MATCH);
        }
    }

    @Test
    void base32FollowsRfc4648AndRoundTrips() {
        assertThat(Totp.Base32.encode("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(Totp.Base32.encode("f".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MY");
        byte[] secret = Totp.newSecret();
        assertThat(secret).hasSize(20);
        assertThat(Totp.Base32.decode(Totp.Base32.encode(secret))).isEqualTo(secret);
        assertThat(Totp.Base32.decode("mzxw 6ytb oi")).isEqualTo("foobar".getBytes(StandardCharsets.US_ASCII));
        assertThatThrownBy(() -> Totp.Base32.decode("01")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void otpauthUriIsWhatAuthenticatorAppsExpect() {
        String uri = Totp.otpauthUri("Tech Forge", "alice@x.test", "foobar".getBytes(StandardCharsets.US_ASCII));
        assertThat(uri).isEqualTo("otpauth://totp/Tech%20Forge:alice%40x.test?secret=MZXW6YTBOI&issuer=Tech%20Forge"
                + "&algorithm=SHA1&digits=6&period=30");
    }

    @Test
    void recoveryCodesAreUniqueReadableAndNormalize() {
        List<String> codes = RecoveryCodes.generate(10);
        assertThat(new HashSet<>(codes)).hasSize(10);
        for (String code : codes) {
            assertThat(code).matches("[A-HJKMNP-Z2-9]{5}-[A-HJKMNP-Z2-9]{5}");
            assertThat(RecoveryCodes.normalize(code.toLowerCase())).isEqualTo(code.replace("-", ""));
        }
        assertThat(RecoveryCodes.normalize(" abcde fghjk ")).isEqualTo("ABCDEFGHJK");
        for (String bad : new String[] {null, "", "ABCDE", "ABCDE-FGHJ0", "ABCDE-FGHJKL"}) {
            assertThat(RecoveryCodes.normalize(bad)).as(String.valueOf(bad)).isNull();
        }
    }
}
