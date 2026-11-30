package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.UserSessionEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository {

    UserSessionEntity save(UserSessionEntity session);

    Optional<UserSessionEntity> findById(UUID id);

    /** Phiên còn hiệu lực của người dùng, mới nhất trước. */
    List<UserSessionEntity> findActiveByUserId(UUID userId, Instant now);

    /**
     * Thu hồi mọi phiên còn mở của người dùng và mọi refresh của các phiên đó, trừ phiên {@code except}
     * (null = không trừ). Ghi các thay đổi đang chờ xuống DB trước, để lệnh cập nhật hàng loạt không làm mất chúng.
     *
     * @return số phiên bị thu hồi
     */
    int revokeAllOfUser(UUID userId, UUID except, Instant at);
}
