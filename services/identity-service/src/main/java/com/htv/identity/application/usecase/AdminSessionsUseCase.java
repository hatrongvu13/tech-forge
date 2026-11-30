package com.htv.identity.application.usecase;

import com.htv.identity.application.AdminGuard;
import com.htv.identity.application.dto.SessionView;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.SessionRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin xem và thu hồi phiên của người khác. Thu hồi cần người kia là cấp dưới ({@link AdminGuard#manageable}). */
@Service
public class AdminSessionsUseCase {

    private final SessionRepository sessions;
    private final AdminGuard guard;
    private final AuditLogRepository audit;
    private final Clock clock;

    public AdminSessionsUseCase(SessionRepository sessions, AdminGuard guard, AuditLogRepository audit, Clock clock) {
        this.sessions = sessions;
        this.guard = guard;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SessionView> list(UUID userId) {
        guard.existing(userId);
        return sessions.findActiveByUserId(userId, clock.instant()).stream().map(s -> SessionView.of(s, null)).toList();
    }

    /** @return số phiên đã thu hồi */
    @Transactional
    public int revokeAll(UUID callerId, String callerIp, UUID userId) {
        guard.manageable(callerId, userId);
        int revoked = sessions.revokeAllOfUser(userId, null, clock.instant());
        audit.save(AuditLogEntity.of(callerId, "SESSIONS_REVOKED", "User", userId.toString(), callerIp,
                "sessions " + revoked));
        return revoked;
    }
}
