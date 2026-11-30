package com.htv.order.interfaces.rest;

import com.htv.api.model.BaseResponse;
import com.htv.api.model.CursorPage;
import com.htv.order.application.dto.OrderView;
import com.htv.order.application.usecase.CreateOrderUseCase;
import com.htv.order.application.usecase.GetOrderUseCase;
import com.htv.order.application.usecase.ListOrdersUseCase;
import com.htv.shared.auth.RequirePermission;
import com.htv.starter.web.ApiResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Đơn hàng. Quyền {@code order:read} và {@code order:create} được quét lúc khởi động và tự đăng ký vào danh mục
 * của identity-service.
 */
@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders", description = "Đơn hàng")
public class OrderController {

    private final ListOrdersUseCase list;
    private final GetOrderUseCase get;
    private final CreateOrderUseCase create;

    public OrderController(ListOrdersUseCase list, GetOrderUseCase get, CreateOrderUseCase create) {
        this.list = list;
        this.get = get;
        this.create = create;
    }

    public record CreateOrderRequest(
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal totalAmount,
            @NotNull @Pattern(regexp = "^[A-Z]{3}$") String currency) {
    }

    @GetMapping
    @RequirePermission(value = "order:read", description = "Xem danh sách và chi tiết đơn hàng")
    @Operation(operationId = "listOrders", summary = "Danh sách đơn, mới nhất trước",
            description = "Phân trang theo con trỏ: gửi lại nguyên văn nextCursor của trang trước làm cursor. "
                    + "nextCursor rỗng là trang cuối. limit mặc định 20, tối đa 100. Cần quyền order:read.")
    public BaseResponse<CursorPage<OrderView>> list(
            @Parameter(description = "Con trỏ của trang trước (chuỗi mờ)") @RequestParam(required = false) String cursor,
            @Parameter(description = "Số đơn mỗi trang, 1-100") @RequestParam(required = false) Integer limit) {
        return ApiResponses.success(list.execute(cursor, limit));
    }

    @GetMapping("/{id}")
    @RequirePermission("order:read")
    @Operation(operationId = "getOrder", summary = "Chi tiết một đơn", description = "Cần quyền order:read. Không có đơn: ORDER-4041 (404).")
    public BaseResponse<OrderView> get(@PathVariable UUID id) {
        return ApiResponses.success(get.execute(id));
    }

    @PostMapping
    @RequirePermission(value = "order:create", description = "Tạo đơn hàng")
    @Operation(operationId = "createOrder", summary = "Tạo đơn", description = "Cần quyền order:create. Trả 201 kèm đơn vừa tạo. "
            + "Không tự thử lại: tạo đơn chưa an toàn để lặp lại.")
    @ResponseStatus(HttpStatus.CREATED)
    public BaseResponse<OrderView> create(@Valid @RequestBody CreateOrderRequest body,
                                                   @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return ApiResponses.success(create.execute(UUID.fromString(jwt.getSubject()), body.totalAmount(),
                body.currency()));
    }
}
