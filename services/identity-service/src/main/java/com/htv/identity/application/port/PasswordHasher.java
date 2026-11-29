package com.htv.identity.application.port;

/** Băm và kiểm mật khẩu. Cài đặt nằm ở infrastructure. */
public interface PasswordHasher {

    /** BCrypt chỉ dùng 72 byte đầu của mật khẩu; lớn hơn mức này thì không chấp nhận. */
    int MAX_PASSWORD_BYTES = 72;

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hash);

    /** Băm giả để thời gian trả lời không khác nhau giữa "không có tài khoản" và "sai mật khẩu". */
    void spendTimeLikeMatch(String rawPassword);
}
