package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.UserRepository;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

@Repository
class JpaUserRepository implements UserRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public UserEntity save(UserEntity user) {
        em.persist(user);
        em.flush();
        return user;
    }

    @Override
    public Optional<UserEntity> findById(UUID id) {
        return Optional.ofNullable(em.find(UserEntity.class, id));
    }

    @Override
    public Optional<UserEntity> findByUsername(String username) {
        return em.createQuery("select u from UserEntity u where lower(u.username) = lower(:username)",
                        UserEntity.class)
                .setParameter("username", username).getResultStream().findFirst();
    }

    @Override
    public boolean existsAny() {
        return !em.createQuery("select u.id from UserEntity u", UUID.class).setMaxResults(1).getResultList().isEmpty();
    }
}
