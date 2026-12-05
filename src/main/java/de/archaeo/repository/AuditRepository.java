package de.archaeo.repository;

import de.archaeo.domain.entity.AuditLog;
import jakarta.persistence.EntityManager;

import java.time.Instant;

/** Только INSERT: UPDATE/DELETE запрещены триггерами БД. */
public final class AuditRepository {
    public void record(EntityManager entityManager, Integer userId, String action, String entity,
                       String entityId, String oldData, String newData, String ip, String host) {
        AuditLog log = new AuditLog();
        log.setTs(Instant.now());
        log.setUserId(userId);
        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId);
        log.setOldData(oldData);
        log.setNewData(newData);
        log.setIp(ip);
        log.setHost(host);
        entityManager.persist(log);
    }

    public long count(EntityManager entityManager) {
        Long count = entityManager.createQuery("select count(a) from AuditLog a", Long.class)
                .getSingleResult();
        return count == null ? 0 : count;
    }

    public long countByAction(EntityManager entityManager, String action) {
        Long count = entityManager.createQuery(
                        "select count(a) from AuditLog a where a.action = :action", Long.class)
                .setParameter("action", action)
                .getSingleResult();
        return count == null ? 0 : count;
    }
}
