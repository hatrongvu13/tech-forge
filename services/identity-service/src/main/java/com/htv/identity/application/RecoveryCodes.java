package com.htv.identity.application;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mã khôi phục MFA: dạng {@code XXXXX-XXXXX}, 10 ký tự từ bảng chữ 31 ký tự dễ đọc (không có 0, O, 1, I, L), khoảng
 * 49 bit ngẫu nhiên mỗi mã. Đủ để chỉ cần HMAC (không cần băm chậm như mật khẩu), vì đoán trúng là bất khả.
 */
public final class RecoveryCodes {

    static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final int LENGTH = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private RecoveryCodes() {
    }

    public static List<String> generate(int count) {
        List<String> codes = new ArrayList<>(count);
        while (codes.size() < count) {
            StringBuilder b = new StringBuilder(LENGTH + 1);
            for (int i = 0; i < LENGTH; i++) {
                if (i == LENGTH / 2) {
                    b.append('-');
                }
                b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            String code = b.toString();
            if (!codes.contains(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    /** Dạng chuẩn để băm: chữ hoa, bỏ dấu gạch và dấu cách. Null nếu không đúng dạng. */
    public static String normalize(String code) {
        if (code == null) {
            return null;
        }
        String c = code.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (c.length() != LENGTH) {
            return null;
        }
        for (int i = 0; i < c.length(); i++) {
            if (ALPHABET.indexOf(c.charAt(i)) < 0) {
                return null;
            }
        }
        return c;
    }
}
