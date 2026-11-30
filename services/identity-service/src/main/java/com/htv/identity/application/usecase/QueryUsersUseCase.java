package com.htv.identity.application.usecase;

import com.htv.api.model.CursorPage;
import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.dto.AssignmentView;
import com.htv.identity.application.dto.UserDetailView;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.identity.domain.repository.UserRepository.UserFilter;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đọc người dùng (quyền {@code user:read}). Không áp luật cấp dưới: xem danh sách không đổi được gì. Người đã xóa chỉ
 * hiện khi lọc {@code status=DELETED}, và không xem chi tiết được.
 */
@Service
public class QueryUsersUseCase {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;
    static final int MAX_QUERY = 100;

    private final UserRepository users;
    private final UserRoleAssignmentRepository assignments;
    private final RoleRepository roles;
    private final AdminGuard guard;
    private final Clock clock;

    public QueryUsersUseCase(UserRepository users, UserRoleAssignmentRepository assignments, RoleRepository roles,
                             AdminGuard guard, Clock clock) {
        this.users = users;
        this.assignments = assignments;
        this.roles = roles;
        this.guard = guard;
        this.clock = clock;
    }

    public record Query(String text, String status, UUID roleId, String cursor, Integer limit) {
    }

    @Transactional(readOnly = true)
    public CursorPage<UserView> list(Query query) {
        int limit = query.limit() == null ? DEFAULT_LIMIT : Math.min(Math.max(query.limit(), 1), MAX_LIMIT);
        String text = query.text() == null || query.text().isBlank() ? null : query.text().trim();
        if (text != null && text.length() > MAX_QUERY) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "query is too long");
        }
        UserFilter filter = new UserFilter(text, parseStatus(query.status()), query.roleId(), clock.instant());
        List<UserEntity> rows = users.findPage(filter, parseCursor(query.cursor()), limit + 1);
        boolean hasMore = rows.size() > limit;
        List<UserEntity> page = hasMore ? rows.subList(0, limit) : rows;
        String next = hasMore ? page.get(page.size() - 1).getId().toString() : null;
        return new CursorPage<>(page.stream().map(UserView::of).toList(), next);
    }

    @Transactional(readOnly = true)
    public UserDetailView get(UUID userId) {
        UserEntity user = guard.existing(userId);
        return new UserDetailView(UserView.of(user), roles(userId));
    }

    @Transactional(readOnly = true)
    public List<AssignmentView> roles(UUID userId) {
        guard.existing(userId);
        Instant now = clock.instant();
        Map<UUID, RoleEntity> byId = new HashMap<>();
        return assignments.findByUserId(userId).stream().map(a -> view(a, now, byId)).toList();
    }

    private AssignmentView view(UserRoleAssignmentEntity a, Instant now, Map<UUID, RoleEntity> cache) {
        RoleEntity role = cache.computeIfAbsent(a.getRoleId(), id -> roles.findById(id).orElse(null));
        return new AssignmentView(a.getId(), a.getRoleId(), role == null ? null : role.getCode(),
                role == null ? null : role.getName(), a.getEffectiveFrom(), a.getEffectiveTo(), a.isEffective(now),
                a.getAssignedBy());
    }

    private static UserStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return UserStatus.valueOf(status.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "unknown status", e);
        }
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
