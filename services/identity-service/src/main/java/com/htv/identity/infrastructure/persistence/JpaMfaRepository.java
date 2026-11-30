package com.htv.identity.infrastructure.persistence;

import com.htv.identity.domain.model.identity.MfaFactorEntity;
import com.htv.identity.domain.model.identity.MfaRecoveryCodeEntity;
import com.htv.identity.domain.repository.MfaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaMfaRepository implements MfaRepository {

    @PersistenceContext
    private EntityManager em;

    @Override
    public MfaFactorEntity save(MfaFactorEntity factor) {
        em.persist(factor);
        em.flush(); // trùng (user_id, type) hiện ra ngay
        return factor;
    }

    @Override
    public Optional<MfaFactorEntity> findFactor(UUID userId) {
        return em.createQuery("select f from MfaFactorEntity f where f.userId = :u", MfaFactorEntity.class)
                .setParameter("u", userId).getResultStream().findFirst();
    }

    @Override
    public int advanceLastUsedStep(UUID factorId, long step, Instant at) {
        return em.createQuery("update MfaFactorEntity f set f.lastUsedStep = :step, f.lastUsedAt = :at, "
                        + "f.updatedAt = :at where f.id = :id and (f.lastUsedStep is null or f.lastUsedStep < :step)")
                .setParameter("step", step).setParameter("at", at).setParameter("id", factorId).executeUpdate();
    }

    @Override
    public void saveRecoveryCodes(List<MfaRecoveryCodeEntity> codes) {
        codes.forEach(em::persist);
        em.flush();
    }

    @Override
    public int useRecoveryCode(UUID userId, String codeHash, Instant at) {
        return em.createQuery("update MfaRecoveryCodeEntity c set c.usedAt = :at "
                        + "where c.userId = :u and c.codeHash = :h and c.usedAt is null")
                .setParameter("at", at).setParameter("u", userId).setParameter("h", codeHash).executeUpdate();
    }

    @Override
    public long countUnusedRecoveryCodes(UUID userId) {
        return em.createQuery("select count(c) from MfaRecoveryCodeEntity c where c.userId = :u and c.usedAt is null",
                Long.class).setParameter("u", userId).getSingleResult();
    }

    @Override
    public void deleteRecoveryCodes(UUID userId) {
        em.flush();
        em.createQuery("delete from MfaRecoveryCodeEntity c where c.userId = :u").setParameter("u", userId)
                .executeUpdate();
    }

    @Override
    public void deleteAll(UUID userId) {
        deleteRecoveryCodes(userId);
        // em.remove (không phải câu DELETE hàng loạt): factor đã nạp trong giao dịch này cũng bị xóa đúng cách
        findFactor(userId).ifPresent(em::remove);
        em.flush();
    }
}
