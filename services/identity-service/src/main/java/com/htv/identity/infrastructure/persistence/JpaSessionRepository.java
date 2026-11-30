package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.repository.SessionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaSessionRepository implements SessionRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public UserSessionEntity save(UserSessionEntity session) {
        em.persist(session);
        em.flush();
        return session;
    }

    @Override
    public Optional<UserSessionEntity> findById(UUID id) {
        return Optional.ofNullable(em.find(UserSessionEntity.class, id));
    }

    @Override
    public List<UserSessionEntity> findActiveByUserId(UUID userId, Instant now) {
        return em.createQuery("select s from UserSessionEntity s where s.userId = :u and s.revokedAt is null "
                        + "and s.expiresAt > :now order by s.id desc", UserSessionEntity.class)
                .setParameter("u", userId).setParameter("now", now).getResultList();
    }

    @Override
    public int revokeAllOfUser(UUID userId, UUID except, Instant at) {
        // Lệnh cập nhật hàng loạt bỏ qua bộ nhớ đệm của EntityManager: ghi thay đổi đang chờ trước, và KHÔNG clear()
        // (clear sẽ bỏ thay đổi của entity mà use case còn đang giữ).
        em.flush();
        String keep = except == null ? "" : " and s.id <> :except";
        var refresh = em.createQuery("update UserTokenEntity t set t.revokedAt = :at, t.updatedAt = :at "
                + "where t.revokedAt is null and t.sessionId in "
                + "(select s.id from UserSessionEntity s where s.userId = :u" + keep + ")");
        var sessions = em.createQuery("update UserSessionEntity s set s.revokedAt = :at, s.updatedAt = :at "
                + "where s.userId = :u and s.revokedAt is null" + keep);
        for (var q : List.of(refresh, sessions)) {
            q.setParameter("at", at).setParameter("u", userId);
            if (except != null) {
                q.setParameter("except", except);
            }
        }
        refresh.executeUpdate();
        return sessions.executeUpdate();
    }
}
