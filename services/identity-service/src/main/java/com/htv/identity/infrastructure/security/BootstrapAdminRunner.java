package com.htv.identity.infrastructure.security;

import com.htv.identity.application.usecase.BootstrapAdminUseCase;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Tạo quản trị đầu tiên khi khởi động nếu có mật khẩu và hệ thống chưa có người dùng nào. */
@Component
class BootstrapAdminRunner implements ApplicationRunner {

    private final BootstrapAdminUseCase useCase;
    private final AuthProperties properties;

    BootstrapAdminRunner(BootstrapAdminUseCase useCase, AuthProperties properties) {
        this.useCase = useCase;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        String password = properties.getBootstrap().getAdminPassword();
        if (password == null || password.isBlank()) {
            return;
        }
        useCase.execute(properties.getBootstrap().getAdminUsername(), password);
    }
}
