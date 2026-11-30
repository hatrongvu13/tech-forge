package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.audit.AuditLogEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository {

    AuditLogEntity save(AuditLogEntity entry);

    /**
     * Một trang nhật ký, mới nhất trước (id UUID v7 tăng theo thời gian).
     *
     * @param after id cuối của trang trước, null = trang đầu
     */
    List<AuditLogEntity> findPage(AuditFilter filter, UUID after, int limit);

    /**
     * Mọi trường null = không lọc.
     *
     * @param actorId người thực hiện
     * @param from    từ thời điểm này (gồm)
     * @param to      tới trước thời điểm này (không gồm)
     */
    record AuditFilter(UUID actorId, String entityType, String entityId, String action, Instant from, Instant to) {
    }
}
