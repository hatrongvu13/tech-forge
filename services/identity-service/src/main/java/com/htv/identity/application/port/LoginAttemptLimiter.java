package com.htv.identity.application.port;

/** Giới hạn số lần đăng nhập sai theo tên đăng nhập (tạm khóa, không khóa vĩnh viễn). */
public interface LoginAttemptLimiter {

    boolean isBlocked(String username);

    void recordFailure(String username);

    void reset(String username);
}
