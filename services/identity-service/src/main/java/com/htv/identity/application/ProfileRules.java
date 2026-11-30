package com.htv.identity.application;

import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.util.regex.Pattern;

/** Luật cho trường hồ sơ người dùng (email kiểm ở lớp REST bằng {@code @Email}). */
public final class ProfileRules {

    static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ().-]{3,32}$");

    private ProfileRules() {
    }

    /** Điện thoại: chữ số, dấu cách và {@code + ( ) . -}, 3 đến 32 ký tự. Rỗng là hợp lệ. */
    public static void checkPhone(String phone) {
        if (phone != null && !phone.isBlank() && !PHONE.matcher(phone.trim()).matches()) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "phone must be digits, spaces and + ( ) . -");
        }
    }
}
