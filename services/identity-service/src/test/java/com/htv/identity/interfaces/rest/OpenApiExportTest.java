package com.htv.identity.interfaces.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.htv.identity.application.usecase.CreateRoleUseCase;
import com.htv.identity.application.usecase.CreateUserUseCase;
import com.htv.identity.application.usecase.GetCurrentUserUseCase;
import com.htv.identity.application.usecase.GetPublicKeysUseCase;
import com.htv.identity.application.usecase.LoginUseCase;
import com.htv.identity.application.usecase.ListRolesUseCase;
import com.htv.identity.application.usecase.LogoutUseCase;
import com.htv.identity.application.usecase.ManageUserRolesUseCase;
import com.htv.identity.application.usecase.RefreshTokenUseCase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Xuất OpenAPI của REST công khai của identity ra {@code target/openapi/identity.json} từ chính các controller.
 * Hợp đồng cho client (Web, Android) sinh từ đây, không viết tay. Không cần DB hay Docker.
 */
@WebMvcTest(controllers = {AuthController.class, MeController.class, JwksController.class, UserAdminController.class,
        RoleAdminController.class, CatalogController.class, MfaController.class})
@AutoConfigureMockMvc(addFilters = false)
@ImportAutoConfiguration({org.springdoc.core.configuration.SpringDocConfiguration.class,
        org.springdoc.core.properties.SpringDocConfigProperties.class,
        org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration.class,
        org.springdoc.core.configuration.SpringDocSpecPropertiesConfiguration.class,
        com.htv.starter.web.OpenApiAutoConfiguration.class})
@Import(OpenApiExportTest.Beans.class)
class OpenApiExportTest {

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @MockitoBean
    LoginUseCase login;
    @MockitoBean
    RefreshTokenUseCase refresh;
    @MockitoBean
    LogoutUseCase logout;
    @MockitoBean
    GetCurrentUserUseCase me;
    @MockitoBean
    GetPublicKeysUseCase keys;
    @MockitoBean
    CreateUserUseCase createUser;
    @MockitoBean
    ManageUserRolesUseCase manageRoles;
    @MockitoBean
    ListRolesUseCase listRoles;
    @MockitoBean
    CreateRoleUseCase createRole;
    @MockitoBean
    com.htv.identity.application.usecase.QueryUsersUseCase queryUsers;
    @MockitoBean
    com.htv.identity.application.usecase.ManageUsersUseCase manageUsers;
    @MockitoBean
    com.htv.identity.application.usecase.ManageRolesUseCase manageRolesAdmin;
    @MockitoBean
    com.htv.identity.application.usecase.SelfServiceUseCase self;
    @MockitoBean
    com.htv.identity.application.usecase.AdminSessionsUseCase adminSessions;
    @MockitoBean
    com.htv.identity.application.usecase.QueryCatalogUseCase catalog;
    @MockitoBean
    com.htv.identity.application.usecase.MfaLoginUseCase mfaLogin;
    @MockitoBean
    com.htv.identity.application.usecase.MfaSelfUseCase mfaSelf;
    @MockitoBean
    com.htv.identity.application.usecase.AdminMfaUseCase adminMfa;

    @Autowired
    MockMvc mvc;

    @Test
    void exportsTheSpecOfTheRealControllers() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();

        assertThat(json).contains("/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                "/api/v1/me", "/.well-known/jwks.json", "bearerAuth", "ErrorResponse", "/api/v1/users",
                "/api/v1/users/{userId}/roles", "/api/v1/roles", "/api/v1/users/{userId}/status",
                "/api/v1/users/{userId}/password", "/api/v1/roles/{roleId}/permissions", "listUsers", "deleteRole",
                "/api/v1/me/password", "/api/v1/me/sessions", "/api/v1/permissions", "/api/v1/audit-logs",
                "/api/v1/users/{userId}/sessions", "/api/v1/auth/mfa/verify", "/api/v1/auth/mfa/enroll/confirm",
                "/api/v1/me/mfa/totp", "/api/v1/me/mfa/disable", "/api/v1/users/{userId}/mfa/reset", "LoginResponse",
                "MFA_ENROLLMENT_REQUIRED");
        Path out = Path.of("target", "openapi", "identity.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json, StandardCharsets.UTF_8);
    }
}
