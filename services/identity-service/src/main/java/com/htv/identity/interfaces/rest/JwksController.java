package com.htv.identity.interfaces.rest;

import com.htv.identity.application.usecase.GetPublicKeysUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Khóa công khai để Gateway và service kiểm chữ ký JWT. Công khai, cho phép lưu đệm ngắn. */
@RestController
@Tag(name = "Auth")
class JwksController {

    private final GetPublicKeysUseCase keys;

    JwksController(GetPublicKeysUseCase keys) {
        this.keys = keys;
    }

    @SecurityRequirements
    @Operation(summary = "Khóa công khai (JWKS) để kiểm chữ ký JWT",
            description = "Dành cho service và Gateway. App client không cần gọi.")
    @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(keys.execute());
    }
}
