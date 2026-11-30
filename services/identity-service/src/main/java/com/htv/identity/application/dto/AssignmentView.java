package com.htv.identity.application.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Một lần gán role cho người dùng.
 *
 * @param active     đang hiệu lực tại lúc đọc
 * @param assignedBy người gán, null nếu không rõ
 */
public record AssignmentView(UUID id, UUID roleId, String roleCode, String roleName, Instant from, Instant to,
                             boolean active, UUID assignedBy) {
}
