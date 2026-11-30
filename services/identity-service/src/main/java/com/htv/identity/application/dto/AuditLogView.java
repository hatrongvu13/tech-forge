package com.htv.identity.application.dto;

import com.htv.identity.domain.model.audit.AuditLogEntity;
import java.time.Instant;
import java.util.UUID;

/** Một dòng nhật ký kiểm toán. {@code actorId} là người thực hiện (null nếu là hệ thống). */
public record AuditLogView(UUID id, Instant createdAt, UUID actorId, String action, String entityType, String entityId,
                           String ipAddress, String detail) {

    public static AuditLogView of(AuditLogEntity l) {
        return new AuditLogView(l.getId(), l.getCreatedAt(), l.getUserId(), l.getAction(), l.getEntityType(),
                l.getEntityId(), l.getIpAddress(), l.getDetail());
    }
}
