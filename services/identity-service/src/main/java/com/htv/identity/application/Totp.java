package com.htv.identity.application;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Mã dùng một lần theo thời gian (TOTP, RFC 6238) với cấu hình mọi ứng dụng xác thực đều hỗ trợ: HMAC-SHA1,
 * 6 chữ số, bước 30 giây. Java thuần, không thư viện ngoài (D5); kiểm bằng vector chuẩn của RFC 6238.
 */
public final class Totp {

    public static final int DIGITS = 6;
    public static final int STEP_SECONDS = 30;
    public static final int SECRET_BYTES = 20;
    /** Chấp nhận bước trước và bước sau bước hiện tại: đồng hồ điện thoại lệch tới 30 giây vẫn dùng được. */
    public static final int WINDOW = 1;
    /** Không có bước nào khớp. */
    public static final long NO_MATCH = -1;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int[] POW10 = {1, 10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};

    private Totp() {
    }

    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    public static long stepOf(Instant at) {
        return Math.floorDiv(at.getEpochSecond(), STEP_SECONDS);
    }

    /** Mã của một bước (RFC 4226 mục 5.3 với bộ đếm là số bước). */
    public static String code(byte[] secret, long step) {
        return code(secret, step, "HmacSHA1", DIGITS);
    }

    static String code(byte[] secret, long step, String algorithm, int digits) {
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(secret, algorithm));
            byte[] h = mac.doFinal(longBytes(step));
            int offset = h[h.length - 1] & 0x0f;
            int binary = ((h[offset] & 0x7f) << 24) | ((h[offset + 1] & 0xff) << 16)
                    | ((h[offset + 2] & 0xff) << 8) | (h[offset + 3] & 0xff);
            return String.format(Locale.ROOT, "%0" + digits + "d", binary % POW10[digits]);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(algorithm + " is not available", e);
        }
    }

    /**
     * Tìm bước khớp mã trong cửa sổ quanh {@code now}, bỏ qua các bước đã dùng ({@code <= lastUsedStep}).
     *
     * @param lastUsedStep bước của lần dùng trước, null nếu chưa dùng
     * @return bước khớp, hoặc {@link #NO_MATCH}
     */
    public static long match(byte[] secret, String code, Instant now, Long lastUsedStep) {
        String given = normalize(code);
        if (given == null) {
            return NO_MATCH;
        }
        long current = stepOf(now);
        long found = NO_MATCH;
        // Duyệt hết cửa sổ dù đã khớp: thời gian chạy không lộ bước nào khớp.
        for (long step = current - WINDOW; step <= current + WINDOW; step++) {
            boolean equal = MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.US_ASCII),
                    given.getBytes(StandardCharsets.US_ASCII));
            if (equal && (lastUsedStep == null || step > lastUsedStep) && found == NO_MATCH) {
                found = step;
            }
        }
        return found;
    }

    /** Chuỗi {@code otpauth://} để ứng dụng xác thực quét (client vẽ thành mã QR). */
    public static String otpauthUri(String issuer, String account, byte[] secret) {
        String label = encode(issuer) + ":" + encode(account);
        return "otpauth://totp/" + label + "?secret=" + Base32.encode(secret) + "&issuer=" + encode(issuer)
                + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + STEP_SECONDS;
    }

    /** Bỏ dấu cách; chỉ nhận đúng {@link #DIGITS} chữ số. */
    private static String normalize(String code) {
        if (code == null) {
            return null;
        }
        String c = code.replace(" ", "");
        if (c.length() != DIGITS) {
            return null;
        }
        for (int i = 0; i < c.length(); i++) {
            if (c.charAt(i) < '0' || c.charAt(i) > '9') {
                return null;
            }
        }
        return c;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static byte[] longBytes(long value) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) (value & 0xff);
            value >>= 8;
        }
        return b;
    }

    /** Base32 theo RFC 4648, không có dấu "=" ở cuối (dạng ứng dụng TOTP dùng). */
    public static final class Base32 {

        private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

        private Base32() {
        }

        public static String encode(byte[] data) {
            StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
            int buffer = 0;
            int bits = 0;
            for (byte b : data) {
                buffer = (buffer << 8) | (b & 0xff);
                bits += 8;
                while (bits >= 5) {
                    out.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31));
                    bits -= 5;
                }
            }
            if (bits > 0) {
                out.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
            }
            return out.toString();
        }

        public static byte[] decode(String text) {
            String s = text.replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
            byte[] out = new byte[s.length() * 5 / 8];
            int buffer = 0;
            int bits = 0;
            int i = 0;
            for (char c : s.toCharArray()) {
                int v = ALPHABET.indexOf(c);
                if (v < 0) {
                    throw new IllegalArgumentException("not base32");
                }
                buffer = (buffer << 5) | v;
                bits += 5;
                if (bits >= 8) {
                    out[i++] = (byte) ((buffer >> (bits - 8)) & 0xff);
                    bits -= 8;
                }
            }
            return out;
        }
    }
}
