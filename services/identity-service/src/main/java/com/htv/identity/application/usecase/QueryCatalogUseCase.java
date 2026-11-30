package com.htv.identity.application.usecase;

import com.htv.api.model.CursorPage;
import com.htv.identity.application.dto.AuditLogView;
import com.htv.identity.application.dto.PermissionView;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.AuditLogRepository.AuditFilter;
import com.htv.identity.domain.repository.PermissionCatalogRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đọc danh mục quyền (chỉ đọc: service tự đăng ký quyền) và nhật ký kiểm toán. */
@Service
public class QueryCatalogUseCase {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    private final PermissionCatalogRepository catalog;
    private final AuditLogRepository audit;

    public QueryCatalogUseCase(PermissionCatalogRepository catalog, AuditLogRepository audit) {
        this.catalog = catalog;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PermissionView> permissions(String serviceName) {
        String service = serviceName == null || serviceName.isBlank() ? null : serviceName.trim();
        return catalog.findAll(service).stream().map(PermissionView::of).toList();
    }

    public record AuditQuery(UUID actorId, String entityType, String entityId, String action, Instant from, Instant to,
                             String cursor, Integer limit) {
    }

    @Transactional(readOnly = true)
    public CursorPage<AuditLogView> auditLogs(AuditQuery q) {
        if (q.from() != null && q.to() != null && !q.from().isBefore(q.to())) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "from must be before to");
        }
        int limit = q.limit() == null ? DEFAULT_LIMIT : Math.min(Math.max(q.limit(), 1), MAX_LIMIT);
        AuditFilter filter = new AuditFilter(q.actorId(), blankToNull(q.entityType()), blankToNull(q.entityId()),
                blankToNull(q.action()), q.from(), q.to());
        List<AuditLogEntity> rows = audit.findPage(filter, parseCursor(q.cursor()), limit + 1);
        boolean hasMore = rows.size() > limit;
        List<AuditLogEntity> page = hasMore ? rows.subList(0, limit) : rows;
        String next = hasMore ? page.get(page.size() - 1).getId().toString() : null;
        return new CursorPage<>(page.stream().map(AuditLogView::of).toList(), next);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static UUID parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(cursor);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "invalid cursor", e);
        }
    }
}
