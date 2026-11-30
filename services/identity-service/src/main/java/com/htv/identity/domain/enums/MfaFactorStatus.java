package com.htv.identity.domain.enums;

/** {@code PENDING}: đã tạo secret, chờ người dùng nhập mã đầu tiên. {@code ACTIVE}: đang dùng khi đăng nhập. */
public enum MfaFactorStatus {
    PENDING,
    ACTIVE
}
