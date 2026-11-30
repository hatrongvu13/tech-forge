package com.htv.techforge.auth

/**
 * Quyền đã cấp có bao trùm quyền cần không? Cùng quy tắc với server (PermissionCodes.covers) và web:
 * "*" bao mọi quyền; "miền:*" bao mọi quyền trong miền; ngoài ra phải trùng chính xác.
 * Chỉ dùng để ẩn/hiện chức năng. Server luôn kiểm quyền thật.
 */
fun covers(granted: String, required: String): Boolean =
    granted == "*" || granted == required || (granted.endsWith(":*") && required.startsWith(granted.dropLast(1)))

fun can(granted: Collection<String>, required: String): Boolean = granted.any { covers(it, required) }
