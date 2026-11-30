package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaUserRoleAssignmentRepository implements UserRoleAssignmentRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public UserRoleAssignmentEntity save(UserRoleAssignmentEntity assignment) {
        em.persist(assignment);
        em.flush();
        return assignment;
    }

    @Override
    public Optional<UserRoleAssignmentEntity> findById(UUID id) {
        return Optional.ofNullable(em.find(UserRoleAssignmentEntity.class, id));
    }

    @Override
    public List<UserRoleAssignmentEntity> findByUserId(UUID userId) {
        return em.createQuery("select ur from UserRoleAssignmentEntity ur where ur.userId = :u order by ur.id desc",
                UserRoleAssignmentEntity.class).setParameter("u", userId).getResultList();
    }

    @Override
    public List<String> findEffectiveMfaRequiredRoleCodes(UUID userId, Instant now) {
        return em.createQuery("""
                select distinct r.code
                from UserRoleAssignmentEntity ur, RoleEntity r
                where ur.userId = :u and r.id = ur.roleId and r.mfaRequired = true
                  and ur.effectiveFrom <= :now and (ur.effectiveTo is null or ur.effectiveTo > :now)
                order by r.code
                """, String.class).setParameter("u", userId).setParameter("now", now).getResultList();
    }

    @Override
    public boolean existsUnexpiredByRoleId(UUID roleId, Instant now) {
        return !em.createQuery("select ur.id from UserRoleAssignmentEntity ur where ur.roleId = :r "
                        + "and (ur.effectiveTo is null or ur.effectiveTo > :now)", UUID.class)
                .setParameter("r", roleId).setParameter("now", now).setMaxResults(1).getResultList().isEmpty();
    }

    @Override
    public int deleteExpiredByRoleId(UUID roleId, Instant now) {
        em.flush();
        return em.createQuery("delete from UserRoleAssignmentEntity ur where ur.roleId = :r "
                        + "and ur.effectiveTo is not null and ur.effectiveTo <= :now")
                .setParameter("r", roleId).setParameter("now", now).executeUpdate();
    }
}
