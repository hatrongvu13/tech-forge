package com.htv.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Chạy Gateway thật với một "service" giả nằm trong cùng tiến trình (route {@code /proxied/**} đi vòng về chính
 * nó). Khóa ký là khóa tạm của test. Không cần Docker, Redis hay identity.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.test",
        "htv.gateway.public-paths=/proxied-public/**,/public/**"})
class GatewayFlowTest {

    private static final int PORT = freePort();
    private static final int MANAGEMENT_PORT = freePort();
    private static final ECKey KEY = generate();

    @DynamicPropertySource
    static void port(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("management.server.port", () -> MANAGEMENT_PORT);
    }

    @Autowired
    ReactiveJwtDecoder decoder;

    private static final AtomicReference<Function<UUID, Mono<Set<String>>>> PERMISSIONS = new AtomicReference<>();
    private static final AtomicInteger LOOKUPS = new AtomicInteger();
    private static final AtomicInteger GUARDED_HITS = new AtomicInteger();

    @BeforeEach
    void reset() {
        PERMISSIONS.set(id -> Mono.just(Set.of()));
        LOOKUPS.set(0);
        GUARDED_HITS.set(0);
    }

    private String tokenFor(Set<String> granted) throws Exception {
        UUID id = UUID.randomUUID();
        PERMISSIONS.set(u -> Mono.just(granted));
        return jwt(KEY, "tech-forge-api", Instant.now().plusSeconds(300), id);
    }

    private final WebTestClient client = WebTestClient.bindToServer().baseUrl("http://localhost:" + PORT).build();

    // ------------------------------------------------------------ helpers

    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ECKey generate() {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID("test-key").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String jwt(ECKey signer, String audience, Instant expires) throws Exception {
        return jwt(signer, audience, expires, UUID.randomUUID());
    }

    private static String jwt(ECKey signer, String audience, Instant expires, UUID subject) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signer.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer("https://identity.test").audience(audience)
                        .subject(subject.toString()).issueTime(new Date())
                        .expirationTime(Date.from(expires)).jwtID(UUID.randomUUID().toString()).build());
        jwt.sign(new ECDSASigner(signer));
        return jwt.serialize();
    }

    private static String valid() throws Exception {
        return jwt(KEY, "tech-forge-api", Instant.now().plusSeconds(300));
    }

    // -------------------------------------------------------------- tests

    @Test
    void requestWithoutJwtIsRejectedWith401InTheStandardShape() {
        client.get().uri("/proxied/headers").exchange().expectStatus().isUnauthorized()
                .expectHeader().exists("X-Trace-Id")
                .expectBody().jsonPath("$.code").isEqualTo("COMMON-4010");
    }

    @Test
    void validJwtReachesTheServiceWithIdentityHeadersStrippedAndTraceAdded() throws Exception {
        Map<?, ?> seen = client.get().uri("/proxied/headers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + valid())
                .header("X-User-Id", "attacker")
                .header("X-Permissions", "*")
                .header("X-Roles", "SUPER_ADMIN")
                .header("X-Source-Service", "identity-service")
                .header("X-Request-Id", "forged")
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(seen).isNotNull();
        assertThat(seen.get("userId")).isNull();
        assertThat(seen.get("permissions")).isNull();
        assertThat(seen.get("roles")).isNull();
        assertThat(seen.get("sourceService")).isNull();
        assertThat(seen.get("requestId")).isNotEqualTo("forged").isNotNull();
        assertThat(seen.get("traceId")).isNotNull();
        assertThat((String) seen.get("authorization")).startsWith("Bearer ");
    }

    @Test
    void safeClientTraceIdIsKeptAndUnsafeOneIsReplaced() throws Exception {
        String auth = "Bearer " + valid();

        client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, auth).header("X-Trace-Id", "abc-123")
                .exchange().expectStatus().isOk().expectHeader().valueEquals("X-Trace-Id", "abc-123");

        client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, auth)
                .header("X-Trace-Id", "bad value\"{}")
                .exchange().expectStatus().isOk().expectHeader().value("X-Trace-Id",
                        v -> assertThat(v).matches("[0-9a-f]{32}"));
    }

    @Test
    void jwtSignedByAnotherKeyIsRejected() throws Exception {
        String forged = jwt(generate(), "tech-forge-api", Instant.now().plusSeconds(300));

        client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + forged)
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void expiredJwtAndWrongAudienceAreRejected() throws Exception {
        String expired = jwt(KEY, "tech-forge-api", Instant.now().minusSeconds(3600));
        String wrongAudience = jwt(KEY, "another-api", Instant.now().plusSeconds(300));

        for (String token : List.of(expired, wrongAudience)) {
            client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange().expectStatus().isUnauthorized();
        }
    }

    @Test
    void publicPathNeedsNoJwtButStillGetsSanitizedHeaders() {
        client.get().uri("/proxied-public/headers").header("X-User-Id", "attacker")
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.userId").doesNotExist();
    }

    @Test
    void preflightIsAnsweredWithoutAJwt() {
        client.options().uri("/proxied/headers").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:5173");
    }


    // ---------------------------------------------------------- quyền thô

    @Test
    void guardedRouteAllowsExactAndCoveringPermissions() throws Exception {
        for (Set<String> granted : List.of(Set.of("order:read"), Set.of("order:*"), Set.of("*"))) {
            client.get().uri("/guarded/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(granted))
                    .exchange().expectStatus().isOk();
        }
        assertThat(GUARDED_HITS.get()).isEqualTo(3);
    }

    @Test
    void guardedRouteRejectsMissingPermissionWith403AndNeverCallsTheService() throws Exception {
        for (Set<String> granted : List.of(Set.<String>of(), Set.of("order:create"), Set.of("user:*"))) {
            client.get().uri("/guarded/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(granted))
                    .exchange().expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("COMMON-4030");
        }
        assertThat(GUARDED_HITS.get()).isZero();
    }

    @Test
    void guardedRouteDeniesWith503WhenPermissionsCannotBeObtained() throws Exception {
        String token = jwt(KEY, "tech-forge-api", Instant.now().plusSeconds(300));
        PERMISSIONS.set(id -> Mono.error(new IllegalStateException("identity and redis are down")));

        client.get().uri("/guarded/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange().expectStatus().isEqualTo(503).expectHeader().exists("Retry-After")
                .expectBody().jsonPath("$.code").isEqualTo("COMMON-5030");
        assertThat(GUARDED_HITS.get()).isZero();
    }

    @Test
    void emptyLookupResultIsTreatedAsUnavailableNotAsAllow() throws Exception {
        String token = jwt(KEY, "tech-forge-api", Instant.now().plusSeconds(300));
        PERMISSIONS.set(id -> Mono.empty());

        client.get().uri("/guarded/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange().expectStatus().isEqualTo(503);
        assertThat(GUARDED_HITS.get()).isZero();
    }

    @Test
    void routeWithoutPermissionMetadataNeverLooksUpPermissions() throws Exception {
        client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, "Bearer " + valid())
                .exchange().expectStatus().isOk();

        assertThat(LOOKUPS.get()).isZero();
    }

    @Test
    void unreachableKeySourceGives503NotA500() {
        client.get().uri("/proxied/headers").header(HttpHeaders.AUTHORIZATION, "Bearer jwks-down")
                .exchange().expectStatus().isEqualTo(503).expectBody().jsonPath("$.code").isEqualTo("COMMON-5030");
    }

    /**
     * Dùng HttpClient của JDK vì nó không tự giải nén (WebTestClient/Reactor Netty có thể giải nén và bỏ header
     * Content-Encoding, làm mất bằng chứng).
     */
    @Test
    void largeJsonIsCompressedForClientsThatAcceptGzipAndSmallJsonIsNot() throws Exception {
        String auth = "Bearer " + valid();
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
        java.util.function.Function<String, java.net.http.HttpResponse<byte[]>> get = path -> {
            try {
                return http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + PORT + path))
                        .header("Authorization", auth).header("Accept-Encoding", "gzip").build(),
                        java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        for (String path : new String[] {"/proxied/big", "/proxied/big-chunked"}) { // có và không có Content-Length
        var big = get.apply(path);
        assertThat(big.headers().allValues("Content-Encoding")).as(path).containsExactly("gzip"); // đúng một lần, không nén hai lớp
        assertThat(big.body().length).isLessThan(Echo.BIG.length() / 5); // lặp lại nhiều nên nén rất tốt
        try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(big.body()))) {
            assertThat(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(Echo.BIG);
        }
        }

        // Phản hồi lỗi của chính Gateway nhỏ và có độ dài biết trước: không nén.
        var small = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + PORT + "/proxied/big"))
                .header("Accept-Encoding", "gzip").build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(small.statusCode()).isEqualTo(401);
        assertThat(small.headers().firstValue("Content-Encoding")).isEmpty();
    }

    @Test
    void kubernetesProbesWorkWithoutAJwtOnTheManagementPort() throws Exception {
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
        for (String probe : new String[] {"liveness", "readiness"}) {
            var response = http.send(java.net.http.HttpRequest.newBuilder(
                    java.net.URI.create("http://localhost:" + MANAGEMENT_PORT + "/actuator/health/" + probe)).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(probe).isEqualTo(200);
            assertThat(response.body()).contains("UP");
        }
        // Cổng quản trị chỉ mở health, info, prometheus: không lộ endpoint khác
        var env = http.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + MANAGEMENT_PORT + "/actuator/env")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(env.statusCode()).isIn(401, 404);
    }

    @Test
    void methodsWithoutARouteGet404() throws Exception {
        client.delete().uri("/api/v1/orders/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + valid()).exchange().expectStatus().isNotFound();
    }

    // -------------------------------------------------- service giả + khóa

    @TestConfiguration
    static class Fixtures {

        @Bean
        @Primary
        ReactiveJwtDecoder testDecoder() {
            DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.ES256,
                    new ImmutableJWKSet<>(new JWKSet(KEY.toPublicJWK()))));
            NimbusReactiveJwtDecoder real = new NimbusReactiveJwtDecoder(
                    jwt -> Mono.fromCallable(() -> processor.process(jwt, null))
                            // như bộ giải mã chuẩn: JWT sai/hết hạn là lỗi của client (401), không phải 500
                            .onErrorMap(com.nimbusds.jose.proc.BadJOSEException.class,
                                    e -> new org.springframework.security.oauth2.jwt.BadJwtException(e.getMessage(), e)));
            real.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer("https://identity.test"),
                    new org.springframework.security.oauth2.jwt.JwtClaimValidator<List<String>>("aud",
                            aud -> aud != null && aud.contains("tech-forge-api"))));
            // "jwks-down" mô phỏng không tải được khóa của identity (lỗi hạ tầng, không phải JWT sai)
            return token -> "jwks-down".equals(token)
                    ? Mono.error(new org.springframework.security.oauth2.jwt.JwtException("Couldn't retrieve remote JWK set"))
                    : real.decode(token);
        }

        @Bean
        @Primary
        PermissionLookup fakeLookup() {
            return id -> {
                LOOKUPS.incrementAndGet();
                return PERMISSIONS.get().apply(id);
            };
        }

        @Bean
        RouteLocator testRoutes(RouteLocatorBuilder builder) {
            String self = "http://localhost:" + PORT;
            return builder.routes()
                    .route("proxied", r -> r.path("/proxied/**")
                            .filters(f -> f.rewritePath("/proxied/(?<rest>.*)", "/echo/${rest}")).uri(self))
                    .route("guarded", r -> r.path("/guarded/**")
                            .filters(f -> f.rewritePath("/guarded/(?<rest>.*)", "/echo/${rest}")
                                    .filter((exchange, chain) -> {
                                        GUARDED_HITS.incrementAndGet();
                                        return chain.filter(exchange);
                                    }))
                            .metadata("permission", "order:read").uri(self))
                    .route("proxied-public", r -> r.path("/proxied-public/**")
                            .filters(f -> f.rewritePath("/proxied-public/(?<rest>.*)", "/public/${rest}")).uri(self))
                    .build();
        }

        @Bean
        Echo echo() {
            return new Echo();
        }
    }

    /** Service giả: trả lại các header nó nhận được. */
    @RestController
    static class Echo {

        static final String BIG = "[" + "\"ORD-ABCDEFGHJK\",".repeat(400) + "\"end\"]";

        @GetMapping(value = "/echo/big", produces = "application/json")
        String big() {
            return BIG;
        }

        /** Cùng nội dung nhưng trả theo luồng: không có Content-Length (chunked), như nhiều phản hồi chuyển tiếp thật. */
        @GetMapping(value = "/echo/big-chunked", produces = "application/json")
        reactor.core.publisher.Flux<String> bigChunked() {
            return reactor.core.publisher.Flux.just(BIG.substring(0, 100), BIG.substring(100));
        }

        @GetMapping({"/echo/headers", "/public/headers"})
        Map<String, String> headers(@RequestHeader HttpHeaders headers) {
            Map<String, String> out = new java.util.HashMap<>();
            put(out, "userId", headers.getFirst("X-User-Id"));
            put(out, "permissions", headers.getFirst("X-Permissions"));
            put(out, "roles", headers.getFirst("X-Roles"));
            put(out, "sourceService", headers.getFirst("X-Source-Service"));
            put(out, "requestId", headers.getFirst("X-Request-Id"));
            put(out, "traceId", headers.getFirst("X-Trace-Id"));
            put(out, "authorization", headers.getFirst(HttpHeaders.AUTHORIZATION));
            return out;
        }

        private static void put(Map<String, String> out, String key, String value) {
            if (value != null) {
                out.put(key, value);
            }
        }
    }
}
