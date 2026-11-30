package com.htv.identity.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.api.model.CursorPage;
import com.htv.identity.application.dto.AuditLogView;
import com.htv.identity.application.usecase.QueryCatalogUseCase;
import com.htv.identity.interfaces.rest.SelfDtos.AuditLogResponse;
import com.htv.identity.interfaces.rest.SelfDtos.PermissionResponse;
import com.htv.shared.auth.RequirePermission;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Danh mục quyền (chỉ đọc) và nhật ký kiểm toán. */
@RestController
@Tag(name = "Audit", description = "Danh mục quyền và nhật ký kiểm toán")
class CatalogController {

    private final QueryCatalogUseCase catalog;

    CatalogController(QueryCatalogUseCase catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/v1/permissions")
    @RequirePermission(value = "permission:read", description = "Xem danh mục quyền")
    @Operation(operationId = "listPermissions", summary = "Danh mục quyền",
            description = "Cần quyền permission:read. Chỉ đọc: mỗi service tự đăng ký quyền của mình khi khởi động. "
                    + "Gồm cả quyền đã tắt (active=false).")
    BaseResponse<List<PermissionResponse>> permissions(
            @Parameter(description = "Chỉ quyền của service này") @RequestParam(required = false) String service) {
        return ApiResponses.success(catalog.permissions(service).stream().map(PermissionResponse::of).toList());
    }

    @GetMapping("/api/v1/audit-logs")
    @RequirePermission(value = "audit:read", description = "Đọc nhật ký kiểm toán")
    @Operation(operationId = "listAuditLogs", summary = "Nhật ký kiểm toán, mới nhất trước",
            description = "Cần quyền audit:read. Phân trang theo con trỏ như danh sách người dùng. limit mặc định 50, "
                    + "tối đa 200. from gồm, to không gồm.")
    BaseResponse<CursorPage<AuditLogResponse>> auditLogs(
            @Parameter(description = "Người thực hiện") @RequestParam(required = false) UUID actorId,
            @Parameter(description = "Ví dụ User, Role, UserRole, Session") @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String entityId,
            @Parameter(description = "Ví dụ USER_STATUS_CHANGED, MFA_RESET") @RequestParam(required = false) String action,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @Parameter(description = "Con trỏ của trang trước (chuỗi mờ)") @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        CursorPage<AuditLogView> page = catalog.auditLogs(new QueryCatalogUseCase.AuditQuery(actorId, entityType,
                entityId, action, from, to, cursor, limit));
        return ApiResponses.success(new CursorPage<>(page.items().stream().map(AuditLogResponse::of).toList(),
                page.nextCursor()));
    }
}
