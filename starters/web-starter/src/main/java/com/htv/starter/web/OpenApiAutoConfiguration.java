package com.htv.starter.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Quy ước OpenAPI chung cho mọi service, để hợp đồng cho client (Web, Android) giống nhau và không phải viết tay
 * ở từng controller:
 *
 * <ul>
 *   <li>Khai báo bearer JWT ({@code bearerAuth}) và mặc định mọi thao tác cần nó. Thao tác công khai ghi
 *       {@code @SecurityRequirements} rỗng.
 *   <li>Mọi thao tác tự có các lỗi chuẩn 400, 401, 403, 500, 503 với cùng dạng {@code ErrorResponse}
 *       (giống {@code BaseResponse} có {@code data} rỗng), trừ khi controller tự khai báo mã đó.
 * </ul>
 */
@AutoConfiguration(beforeName = "org.springdoc.core.configuration.SpringDocConfiguration")
@ConditionalOnClass(OpenAPI.class)
@ConditionalOnProperty(prefix = "htv.web", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OpenApiAutoConfiguration {

    static final String BEARER = "bearerAuth";
    static final String ERROR_SCHEMA = "ErrorResponse";
    private static final Map<String, String> STANDARD_ERRORS = Map.of(
            "400", "Yêu cầu không hợp lệ", "401", "Thiếu hoặc sai JWT", "403", "Không đủ quyền",
            "500", "Lỗi hệ thống", "503", "Dịch vụ tạm thời không dùng được, thử lại sau");

    @Bean
    @ConditionalOnMissingBean
    OpenAPI platformOpenApi(@Value("${spring.application.name:service}") String name) {
        return new OpenAPI()
                .info(new Info().title(name).version("v1"))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    OpenApiCustomizer standardErrorResponses() {
        return openApi -> {
            // OpenAPI 3.1: kiểu khai báo bằng addType (setType kiểu cũ không được ghi ra)
            Schema<?> error = typed("object", null)
                    .addProperty("traceId", typed("string", "Mã truy vết, gửi kèm khi báo lỗi"))
                    .addProperty("code", typed("string", "Mã lỗi, ví dụ COMMON-4030"))
                    .addProperty("message", typed("string", null))
                    .addProperty("data", typed("null", "Luôn rỗng khi lỗi"));
            error.setRequired(List.of("code", "message"));
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSchemas(ERROR_SCHEMA, error);
            markEnvelopeRequired(openApi.getComponents().getSchemas());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                STANDARD_ERRORS.forEach((status, description) -> {
                    if (operation.getResponses().get(status) == null) {
                        operation.getResponses().addApiResponse(status, new ApiResponse().description(description)
                                .content(new Content().addMediaType("application/json", new MediaType().schema(
                                        new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA)))));
                    }
                });
            }));
        };
    }

    /**
     * Phong bì chung luôn có {@code code} và {@code message}; trang theo con trỏ luôn có {@code items}
     * ({@code nextCursor} rỗng ở trang cuối; {@code data} vắng mặt khi lỗi). Khai báo "bắt buộc" để client sinh mã không coi chúng là rỗng.
     */
    @SuppressWarnings("rawtypes")
    private static void markEnvelopeRequired(Map<String, Schema> schemas) {
        schemas.forEach((name, schema) -> {
            if (name.startsWith("BaseResponse")) {
                schema.setRequired(List.of("code", "message"));
            } else if (name.startsWith("CursorPage")) {
                schema.setRequired(List.of("items"));
                Schema next = schema.getProperties() == null ? null : (Schema) schema.getProperties().get("nextCursor");
                if (next != null && next.getTypes() != null) {
                    next.addType("null"); // OpenAPI 3.1: rỗng khi là trang cuối
                }
            }
        });
    }

    @SuppressWarnings("rawtypes")
    private static Schema typed(String type, String description) {
        Schema<?> schema = new Schema<>();
        schema.addType(type);
        schema.setDescription(description);
        return schema;
    }
}
