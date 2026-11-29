package com.htv.order.interfaces.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.htv.order.application.usecase.CreateOrderUseCase;
import com.htv.order.application.usecase.GetOrderUseCase;
import com.htv.order.application.usecase.ListOrdersUseCase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Xuất OpenAPI của REST công khai của order ra {@code target/openapi/order.json} từ chính controller.
 * Không cần DB hay Docker.
 */
// Bộ kiểm JWT (resource server) cần cấu hình bảo mật đầy đủ mà lát cắt web không có, và không liên quan tới việc xuất spec.
@WebMvcTest(controllers = OrderController.class, properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration")
@AutoConfigureMockMvc(addFilters = false)
@ImportAutoConfiguration({org.springdoc.core.configuration.SpringDocConfiguration.class,
        org.springdoc.core.properties.SpringDocConfigProperties.class,
        org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration.class,
        org.springdoc.core.configuration.SpringDocSpecPropertiesConfiguration.class,
        com.htv.starter.web.OpenApiAutoConfiguration.class})
class OpenApiExportTest {

    @MockitoBean
    ListOrdersUseCase list;
    @MockitoBean
    GetOrderUseCase get;
    @MockitoBean
    CreateOrderUseCase create;

    @Autowired
    MockMvc mvc;

    @Test
    void exportsTheSpecOfTheRealController() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();

        assertThat(json).contains("/api/v1/orders", "/api/v1/orders/{id}", "bearerAuth");
        Path out = Path.of("target", "openapi", "order.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json, StandardCharsets.UTF_8);
    }
}
