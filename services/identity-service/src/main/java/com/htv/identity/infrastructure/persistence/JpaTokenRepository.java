package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.identity.UserTokenEntity;
import com.htv.identity.domain.repository.TokenRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

@Repository
class JpaTokenRepository implements TokenRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public UserTokenEntity save(UserTokenEntity token) {
        em.persist(token);
        em.flush();
        return token;
    }

    @Override
    public Optional<UserTokenEntity> findByHash(String tokenHash) {
        return em.createQuery("select t from UserTokenEntity t where t.tokenHash = :hash", UserTokenEntity.class)
                .setParameter("hash", tokenHash).getResultStream().findFirst();
    }

    @Override
    public int revokeIfActive(UUID tokenId, Instant at) {
        int rows = em.createQuery("update UserTokenEntity t set t.revokedAt = :at, t.updatedAt = :at "
                        + "where t.id = :id and t.revokedAt is null")
                .setParameter("at", at).setParameter("id", tokenId).executeUpdate();
        em.clear();
        return rows;
    }

    @Override
    public int revokeAllOfSession(UUID sessionId, Instant at) {
        int rows = em.createQuery("update UserTokenEntity t set t.revokedAt = :at, t.updatedAt = :at "
                        + "where t.sessionId = :sid and t.revokedAt is null")
                .setParameter("at", at).setParameter("sid", sessionId).executeUpdate();
        em.clear();
        return rows;
    }
}
