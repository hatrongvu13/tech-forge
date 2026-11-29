package com.htv.identity.infrastructure.security;

import com.htv.identity.application.port.PasswordHasher;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;

class BcryptPasswordHasher implements PasswordHasher {

    private final PasswordEncoder encoder;
    /** Băm của một chuỗi ngẫu nhiên, tính một lần lúc khởi động, chỉ để tốn thời gian như một lần so khớp thật. */
    private final String decoyHash;

    BcryptPasswordHasher(PasswordEncoder encoder) {
        this.encoder = encoder;
        this.decoyHash = encoder.encode(UUID.randomUUID().toString());
    }

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String hash) {
        return encoder.matches(rawPassword, hash);
    }

    @Override
    public void spendTimeLikeMatch(String rawPassword) {
        // kết quả bỏ đi; chuỗi quá dài bị cắt để không vượt giới hạn 72 byte của BCrypt
        String bounded = rawPassword.length() > MAX_PASSWORD_BYTES
                ? rawPassword.substring(0, MAX_PASSWORD_BYTES) : rawPassword;
        encoder.matches(bounded, decoyHash);
    }
}
