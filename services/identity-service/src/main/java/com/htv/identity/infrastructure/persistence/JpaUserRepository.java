package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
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
    public void flush() {
        em.flush();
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

    @Override
    public List<UserEntity> findPage(UserFilter filter, UUID after, int limit) {
        // Ghép điều kiện theo bộ lọc có mặt (tham số luôn bind, không ghép giá trị vào chuỗi truy vấn).
        List<String> where = new ArrayList<>();
        where.add(filter.status() == null ? "u.status <> :deleted" : "u.status = :status");
        if (after != null) {
            where.add("u.id < :after");
        }
        if (filter.query() != null) {
            where.add("(lower(u.username) like :q escape '\\' or lower(u.email) like :q escape '\\' "
                    + "or lower(u.fullName) like :q escape '\\')");
        }
        if (filter.roleId() != null) {
            where.add("exists (select 1 from UserRoleAssignmentEntity ur where ur.userId = u.id "
                    + "and ur.roleId = :roleId and (ur.effectiveTo is null or ur.effectiveTo > :now))");
        }
        TypedQuery<UserEntity> query = em.createQuery(
                "select u from UserEntity u where " + String.join(" and ", where) + " order by u.id desc",
                UserEntity.class);
        if (filter.status() == null) {
            query.setParameter("deleted", UserStatus.DELETED);
        } else {
            query.setParameter("status", filter.status());
        }
        if (after != null) {
            query.setParameter("after", after);
        }
        if (filter.query() != null) {
            query.setParameter("q", likePrefix(filter.query()));
        }
        if (filter.roleId() != null) {
            query.setParameter("roleId", filter.roleId()).setParameter("now", filter.now());
        }
        return query.setMaxResults(limit).getResultList();
    }

    /** Tiền tố cho LIKE, thoát ký tự đại diện để người dùng gõ "%" không thành "mọi thứ". */
    static String likePrefix(String q) {
        String escaped = q.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return escaped + "%";
    }
}
