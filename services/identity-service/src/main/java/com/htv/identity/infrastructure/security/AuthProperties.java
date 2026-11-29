package com.htv.identity.infrastructure.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/** Thuộc tính {@code htv.identity.*}: phát hành JWT, giới hạn đăng nhập sai, người quản trị đầu tiên. */
@ConfigurationProperties(prefix = "htv.identity")
public class AuthProperties {

    private final Jwt jwt = new Jwt();
    private final Login login = new Login();
    private final Bootstrap bootstrap = new Bootstrap();

    public Jwt getJwt() {
        return jwt;
    }

    public Login getLogin() {
        return login;
    }

    public Bootstrap getBootstrap() {
        return bootstrap;
    }

    public static class Jwt {

        /** Giá trị claim {@code iss}. Bắt buộc, phải khớp cấu hình của Gateway và service. */
        private String issuer;
        /** Giá trị claim {@code aud}. */
        private String audience = "tech-forge-api";
        private Duration accessTtl = Duration.ofMinutes(5);
        /** Tuổi tối đa của một phiên (cũng là hạn của refresh). */
        private Duration sessionTtl = Duration.ofDays(14);
        /**
         * File JWKS (JSON) chứa khóa EC P-256 có phần riêng. Khóa ĐẦU TIÊN dùng để ký, mọi khóa được công bố ở JWKS.
         * Luân chuyển khóa: thêm khóa mới lên đầu, giữ khóa cũ đến khi JWT cũ hết hạn.
         */
        private Resource keysLocation;
        /** Chỉ cho phát triển: tự sinh khóa mỗi lần khởi động (JWT cũ mất hiệu lực khi khởi động lại). */
        private boolean ephemeralKey = false;

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getAudience() {
            return audience;
        }

        public void setAudience(String audience) {
            this.audience = audience;
        }

        public Duration getAccessTtl() {
            return accessTtl;
        }

        public void setAccessTtl(Duration accessTtl) {
            this.accessTtl = accessTtl;
        }

        public Duration getSessionTtl() {
            return sessionTtl;
        }

        public void setSessionTtl(Duration sessionTtl) {
            this.sessionTtl = sessionTtl;
        }

        public Resource getKeysLocation() {
            return keysLocation;
        }

        public void setKeysLocation(Resource keysLocation) {
            this.keysLocation = keysLocation;
        }

        public boolean isEphemeralKey() {
            return ephemeralKey;
        }

        public void setEphemeralKey(boolean ephemeralKey) {
            this.ephemeralKey = ephemeralKey;
        }
    }

    public static class Login {

        private int maxFailures = 5;
        private Duration lockout = Duration.ofMinutes(15);

        public int getMaxFailures() {
            return maxFailures;
        }

        public void setMaxFailures(int maxFailures) {
            this.maxFailures = maxFailures;
        }

        public Duration getLockout() {
            return lockout;
        }

        public void setLockout(Duration lockout) {
            this.lockout = lockout;
        }
    }

    public static class Bootstrap {

        private String adminUsername = "admin";
        /** Rỗng = không tạo. Chỉ có tác dụng khi chưa có người dùng nào. Truyền bằng biến môi trường. */
        private String adminPassword;

        public String getAdminUsername() {
            return adminUsername;
        }

        public void setAdminUsername(String adminUsername) {
            this.adminUsername = adminUsername;
        }

        public String getAdminPassword() {
            return adminPassword;
        }

        public void setAdminPassword(String adminPassword) {
            this.adminPassword = adminPassword;
        }
    }
}
