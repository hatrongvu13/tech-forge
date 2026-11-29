package com.htv.order.domain;

import com.htv.shared.common.ErrorCode;

/** Mã lỗi riêng của order-service. Tiền tố {@code ORDER}. */
public enum OrderErrorCode implements ErrorCode {
    ORDER_NOT_FOUND("ORDER-4041", "Order not found", 404, 5);

    private final String code;
    private final String message;
    private final int httpStatus;
    private final int grpcStatus;

    OrderErrorCode(String code, String message, int httpStatus, int grpcStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
        this.grpcStatus = grpcStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public int grpcStatus() {
        return grpcStatus;
    }
}
