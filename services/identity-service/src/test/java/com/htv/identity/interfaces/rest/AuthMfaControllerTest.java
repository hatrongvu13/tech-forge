package com.htv.identity.interfaces.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.htv.identity.application.dto.LoginResult;
import com.htv.identity.application.dto.TokenPair;
import com.htv.identity.application.port.MfaChallengeStore.Purpose;
import com.htv.identity.application.usecase.LoginUseCase;
import com.htv.identity.application.usecase.LogoutUseCase;
import com.htv.identity.application.usecase.MfaLoginUseCase;
import com.htv.identity.application.usecase.RefreshTokenUseCase;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Hình dạng phản hồi đăng nhập khi cần MFA, và cookie refresh của web sau bước nhập mã. */
@WebMvcTest(controllers = AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(AuthMfaControllerTest.Beans.class)
class AuthMfaControllerTest {

    static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @MockitoBean
    LoginUseCase login;
    @MockitoBean
    RefreshTokenUseCase refresh;
    @MockitoBean
    LogoutUseCase logout;
    @MockitoBean
    MfaLoginUseCase mfa;

    @Autowired
    MockMvc mvc;

    private MockHttpServletResponse call(String path, String json, String client) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).header("X-Client-Type", client)
                .content(json)).andReturn().getResponse();
    }

    @Test
    void loginNeedingMfaReturnsAChallengeAndNoTokenOrCookie() throws Exception {
        when(login.execute(any())).thenReturn(LoginResult.mfa("abc", Purpose.VERIFY, NOW.plusSeconds(300)));

        MockHttpServletResponse r = call("/api/v1/auth/login", "{\"username\":\"alice\",\"password\":\"x\"}", "web");

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getContentAsString()).contains("\"status\":\"MFA_REQUIRED\"", "\"challengeId\":\"abc\"",
                "\"challengeExpiresIn\":300", "RECOVERY_CODE").doesNotContain("\"accessToken\":\"");
        assertThat(r.getHeader("Set-Cookie")).isNull();
        assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void enrollmentRequiredOffersOnlyTotp() throws Exception {
        when(login.execute(any())).thenReturn(LoginResult.mfa("abc", Purpose.ENROLL, NOW.plusSeconds(300)));
        String body = call("/api/v1/auth/login", "{\"username\":\"alice\",\"password\":\"x\"}", "android").getContentAsString();
        assertThat(body).contains("\"status\":\"MFA_ENROLLMENT_REQUIRED\"", "\"methods\":[\"TOTP\"]");
    }

    @Test
    void plainLoginStillReturnsTokensWithStatusAuthenticated() throws Exception {
        when(login.execute(any())).thenReturn(LoginResult.authenticated(
                new TokenPair("jwt", NOW.plusSeconds(300), "refresh-value", NOW.plusSeconds(3600))));
        MockHttpServletResponse r = call("/api/v1/auth/login", "{\"username\":\"alice\",\"password\":\"x\"}", "android");
        assertThat(r.getContentAsString()).contains("\"status\":\"AUTHENTICATED\"", "\"accessToken\":\"jwt\"",
                "\"refreshToken\":\"refresh-value\"", "\"expiresIn\":300");
    }

    @Test
    void verifyingOnTheWebSetsTheRefreshCookieAndKeepsItOutOfTheBody() throws Exception {
        when(mfa.verify(eq("abc"), eq("123456"), isNull(), eq("web")))
                .thenReturn(new TokenPair("jwt", NOW.plusSeconds(300), "refresh-value", NOW.plusSeconds(3600)));

        MockHttpServletResponse r = call("/api/v1/auth/mfa/verify", "{\"challengeId\":\"abc\",\"code\":\"123456\"}", "web");

        assertThat(r.getContentAsString()).contains("\"status\":\"AUTHENTICATED\"").doesNotContain("refresh-value");
        assertThat(r.getHeader("Set-Cookie")).contains("refresh_token=refresh-value", "HttpOnly", "Secure", "SameSite=Strict");
    }

    @Test
    void verifyNeedsAChallengeId() throws Exception {
        assertThat(call("/api/v1/auth/mfa/verify", "{\"code\":\"123456\"}", "web").getStatus()).isEqualTo(400);
    }
}
