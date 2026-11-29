package com.htv.order.infrastructure.persistence;

import com.htv.order.domain.model.OrderEntity;
import com.htv.order.domain.repository.OrderRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaOrderRepository implements OrderRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public OrderEntity save(OrderEntity order) {
        em.persist(order);
        em.flush();
        return order;
    }

    @Override
    public Optional<OrderEntity> findById(UUID id) {
        return Optional.ofNullable(em.find(OrderEntity.class, id));
    }

    @Override
    public List<OrderEntity> findNewestAfter(UUID after, int limit) {
        TypedQuery<OrderEntity> query = after == null
                ? em.createQuery("select o from OrderEntity o order by o.id desc", OrderEntity.class)
                : em.createQuery("select o from OrderEntity o where o.id < :after order by o.id desc",
                        OrderEntity.class).setParameter("after", after);
        return query.setMaxResults(limit).getResultList();
    }
}
