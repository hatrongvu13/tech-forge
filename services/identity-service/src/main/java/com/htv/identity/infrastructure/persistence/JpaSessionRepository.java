package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.identity.UserSessionEntity;
import com.htv.identity.domain.repository.SessionRepository;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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
}
