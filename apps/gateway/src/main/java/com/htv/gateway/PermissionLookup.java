package com.htv.gateway;

import java.util.Set;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * Quyền hiệu lực của một người dùng. Lỗi (không lấy được dữ liệu đáng tin) là tín hiệu lỗi của {@link Mono},
 * không bao giờ là tập rỗng giả: tập rỗng nghĩa là "người này không có quyền nào".
 */
interface PermissionLookup {

    Mono<Set<String>> permissionsOf(UUID userId);
}
