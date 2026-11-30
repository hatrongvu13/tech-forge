package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.repository.RoleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaRoleRepository implements RoleRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public RoleEntity save(RoleEntity role) {
        em.persist(role);
        em.flush();
        return role;
    }

    @Override
    public void flush() {
        em.flush();
    }

    @Override
    public Optional<RoleEntity> findById(UUID id) {
        return Optional.ofNullable(em.find(RoleEntity.class, id));
    }

    @Override
    public boolean existsByCode(String code) {
        return !em.createQuery("select r.id from RoleEntity r where r.code = :code", UUID.class)
                .setParameter("code", code).setMaxResults(1).getResultList().isEmpty();
    }

    @Override
    public void bumpVersion(RoleEntity role) {
        em.lock(role, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    }

    @Override
    public void delete(RoleEntity role) {
        em.remove(role);
        em.flush();
    }

    @Override
    public List<RoleSummary> findAllWithPermissions(Instant now) {
        List<RoleEntity> roles = em.createQuery("select r from RoleEntity r order by r.code", RoleEntity.class).getResultList();
        // Ba truy vấn đơn giản rồi ghép trong bộ nhớ: tránh join nhân dòng, và số role nhỏ.
        Map<UUID, List<String>> byRole = new HashMap<>();
        for (Object[] row : em.createQuery("""
                select rp.roleId, p.code
                from RolePermissionEntity rp, PermissionEntity p
                where p.id = rp.permissionId and p.active = true
                """, Object[].class).getResultList()) {
            byRole.computeIfAbsent((UUID) row[0], k -> new ArrayList<>()).add((String) row[1]);
        }
        Map<UUID, Long> users = new HashMap<>();
        for (Object[] row : em.createQuery("""
                select ur.roleId, count(distinct ur.userId)
                from UserRoleAssignmentEntity ur
                where ur.effectiveFrom <= :now and (ur.effectiveTo is null or ur.effectiveTo > :now)
                group by ur.roleId
                """, Object[].class).setParameter("now", now).getResultList()) {
            users.put((UUID) row[0], (Long) row[1]);
        }
        return roles.stream().map(r -> {
            List<String> codes = new ArrayList<>(byRole.getOrDefault(r.getId(), List.of()));
            codes.sort(Comparator.naturalOrder());
            return new RoleSummary(r.getId(), r.getCode(), r.getName(), r.getDescription(), r.isSystemRole(),
                    r.isMfaRequired(), r.getVersion(), users.getOrDefault(r.getId(), 0L), codes);
        }).toList();
    }
}
