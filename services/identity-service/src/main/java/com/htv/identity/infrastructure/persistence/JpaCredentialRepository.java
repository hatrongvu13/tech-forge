package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.enums.CredentialType;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.repository.CredentialRepository;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

@Repository
class JpaCredentialRepository implements CredentialRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public UserCredentialEntity save(UserCredentialEntity credential) {
        em.persist(credential);
        em.flush();
        return credential;
    }

    @Override
    public Optional<UserCredentialEntity> findLocalByUserId(UUID userId) {
        return em.createQuery("select c from UserCredentialEntity c where c.userId = :userId and c.type = :type",
                        UserCredentialEntity.class)
                .setParameter("userId", userId).setParameter("type", CredentialType.LOCAL)
                .getResultStream().findFirst();
    }
}
