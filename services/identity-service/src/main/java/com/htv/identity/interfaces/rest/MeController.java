package com.htv.identity.interfaces.rest;

import com.htv.identity.application.usecase.GetCurrentUserUseCase;
import com.htv.identity.interfaces.rest.AuthDtos.MeResponse;
import com.htv.api.model.BaseResponse;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Người đang đăng nhập. Danh sách quyền chỉ để client ẩn/hiện chức năng, không thay cho việc kiểm ở server. */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Me", description = "Người đang đăng nhập")
class MeController {

    private final GetCurrentUserUseCase currentUser;

    MeController(GetCurrentUserUseCase currentUser) {
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Thông tin người dùng và quyền hiệu lực",
            description = "Quyền chỉ để ẩn/hiện chức năng trên giao diện. Server luôn kiểm quyền thật ở mỗi lời gọi.")
    BaseResponse<MeResponse> me(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        GetCurrentUserUseCase.CurrentUser user = currentUser.execute(UUID.fromString(jwt.getSubject()));
        return ApiResponses.success(new MeResponse(user.id(), user.username(), user.email(), user.fullName(),
                user.permissions()));
    }
}
