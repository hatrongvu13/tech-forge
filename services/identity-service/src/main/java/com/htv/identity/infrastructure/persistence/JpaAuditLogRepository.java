package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaAuditLogRepository implements AuditLogRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public AuditLogEntity save(AuditLogEntity entry) {
        em.persist(entry);
        return entry;
    }

    @Override
    public List<AuditLogEntity> findPage(AuditFilter filter, UUID after, int limit) {
        // Điều kiện ghép theo bộ lọc có mặt; giá trị luôn đi qua tham số.
        List<String> where = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        add(where, params, "l.id < :after", "after", after);
        add(where, params, "l.userId = :actor", "actor", filter.actorId());
        add(where, params, "l.entityType = :type", "type", filter.entityType());
        add(where, params, "l.entityId = :entity", "entity", filter.entityId());
        add(where, params, "l.action = :action", "action", filter.action());
        add(where, params, "l.createdAt >= :from", "from", filter.from());
        add(where, params, "l.createdAt < :to", "to", filter.to());
        String jpql = "select l from AuditLogEntity l"
                + (where.isEmpty() ? "" : " where " + String.join(" and ", where)) + " order by l.id desc";
        TypedQuery<AuditLogEntity> query = em.createQuery(jpql, AuditLogEntity.class);
        params.forEach(query::setParameter);
        return query.setMaxResults(limit).getResultList();
    }

    private static void add(List<String> where, Map<String, Object> params, String clause, String name, Object value) {
        if (value != null) {
            where.add(clause);
            params.put(name, value);
        }
    }
}
