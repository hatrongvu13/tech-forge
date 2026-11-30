package com.htv.identity.domain;

import com.htv.shared.common.ErrorCode;

/** Mã lỗi riêng của identity-service. Tiền tố {@code IDENTITY}. */
public enum IdentityErrorCode implements ErrorCode {

    INVALID_ASSIGNMENT_PERIOD("IDENTITY-4001", "Invalid assignment period", 400, 3),
    INVALID_PASSWORD("IDENTITY-4002", "Password does not meet the policy", 400, 3),
    UNKNOWN_PERMISSION("IDENTITY-4003", "Unknown or inactive permission", 400, 3),
    INVALID_STATUS_TRANSITION("IDENTITY-4004", "Invalid status change", 400, 3),
    /** Phải gửi đúng một trong hai: mã TOTP hoặc mã khôi phục. */
    INVALID_MFA_REQUEST("IDENTITY-4005", "Send either a code or a recovery code", 400, 3),
    /** Người gọi không được cấp cho người khác (hay tạo role chứa) quyền mà chính họ không có: chặn leo thang đặc quyền. */
    PRIVILEGE_ESCALATION("IDENTITY-4031", "You cannot grant permissions you do not hold", 403, 7),
    /** Người kia có quyền mà người gọi không có (không phải cấp dưới), hoặc là chính người gọi. */
    NOT_SUBORDINATE("IDENTITY-4032", "You can only manage users below you", 403, 7),
    MFA_REQUIRED_BY_POLICY("IDENTITY-4033", "MFA is required for this account and cannot be turned off", 403, 7),
    /** Dùng chung cho sai tên, sai mật khẩu, tài khoản bị khóa/tắt: không cho biết lý do (chống dò tài khoản). */
    INVALID_CREDENTIALS("IDENTITY-4011", "Invalid username or password", 401, 16),
    INVALID_REFRESH_TOKEN("IDENTITY-4012", "Invalid or expired refresh token", 401, 16),
    /** Dùng chung cho mã sai và mã đã dùng. */
    INVALID_MFA_CODE("IDENTITY-4013", "Invalid verification code", 401, 16),
    INVALID_MFA_CHALLENGE("IDENTITY-4014", "Sign-in step expired, sign in again", 401, 16),
    USER_ALREADY_EXISTS("IDENTITY-4091", "User already exists", 409, 6),
    ROLE_ALREADY_EXISTS("IDENTITY-4092", "Role already exists", 409, 6),
    ROLE_IN_USE("IDENTITY-4093", "Role is still assigned to users", 409, 9),
    /** {@code version} gửi lên đã cũ: người khác vừa sửa. Tải lại rồi thử lại. */
    VERSION_CONFLICT("IDENTITY-4094", "The record was changed by someone else", 409, 10),
    /** Thao tác sẽ làm hệ thống không còn ai giữ {@code *} (tự khóa mình ngoài hệ thống). */
    LAST_SUPER_ADMIN("IDENTITY-4095", "This would remove the last super administrator", 409, 9),
    SYSTEM_ROLE_IMMUTABLE("IDENTITY-4096", "System roles cannot be changed or deleted", 409, 9),
    /** Đã bật MFA: muốn đăng ký lại thì tắt trước (hoặc nhờ admin reset). */
    MFA_ALREADY_ENROLLED("IDENTITY-4097", "MFA is already set up", 409, 9),
    TOO_MANY_LOGIN_ATTEMPTS("IDENTITY-4291", "Too many failed attempts, try again later", 429, 8),
    USER_NOT_FOUND("IDENTITY-4041", "User not found", 404, 5),
    ROLE_NOT_FOUND("IDENTITY-4042", "Role not found", 404, 5),
    PERMISSION_NOT_FOUND("IDENTITY-4043", "Permission not found", 404, 5),
    ASSIGNMENT_NOT_FOUND("IDENTITY-4044", "Role assignment not found", 404, 5),
    MFA_NOT_ENROLLED("IDENTITY-4045", "MFA is not set up", 404, 5),
    MFA_DISABLED("IDENTITY-4046", "MFA is not enabled on this system", 404, 5),
    SESSION_NOT_FOUND("IDENTITY-4047", "Session not found", 404, 5);

    private final String code;
    private final String message;
    private final int httpStatus;
    private final int grpcStatus;

    IdentityErrorCode(String code, String message, int httpStatus, int grpcStatus) {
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
