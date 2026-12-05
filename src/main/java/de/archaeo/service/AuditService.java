package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.AuditLog;
import de.archaeo.repository.AuditRepository;
import de.archaeo.security.ClientInfo;

import java.time.Instant;
import java.util.List;

/** Запись событий аудита в отдельной транзакции. */
public final class AuditService {
    private final JpaFactory jpa;
    private final AuditRepository repository;

    public AuditService(JpaFactory jpa, AuditRepository repository) {
        this.jpa = jpa;
        this.repository = repository;
    }

    public void record(Integer userId, String action, String entity, String entityId,
                       String oldData, String newData) {
        jpa.write(entityManager -> {
            repository.record(entityManager, userId, action, entity, entityId,
                    oldData, newData, ClientInfo.ip(), ClientInfo.host());
            return null;
        });
    }

    public long count() {
        return jpa.read(repository::count);
    }

    public List<AuditEntry> recent(int limit) {
        return jpa.read(entityManager -> entityManager.createQuery(
                        "select a from AuditLog a order by a.ts desc, a.id desc", AuditLog.class)
                .setMaxResults(Math.max(1, Math.min(limit, 10_000)))
                .getResultList().stream().map(AuditEntry::from).toList());
    }

    public List<AuditEntry> forEntity(String entity, String entityId, int limit) {
        return jpa.read(entityManager -> entityManager.createQuery("""
                        select a from AuditLog a
                        where a.entity = :entity and a.entityId = :entityId
                        order by a.ts desc, a.id desc
                        """, AuditLog.class)
                .setParameter("entity", entity)
                .setParameter("entityId", entityId)
                .setMaxResults(Math.max(1, Math.min(limit, 1000)))
                .getResultList().stream().map(AuditEntry::from).toList());
    }

    public List<AuditEntry> filter(String user, String entity, String action,
                                   Instant from, Instant to, int limit) {
        StringBuilder jpql = new StringBuilder("select a from AuditLog a where 1=1");
        if (user != null && !user.isBlank()) {
            jpql.append(" and a.userId = :user");
        }
        if (entity != null && !entity.isBlank()) {
            jpql.append(" and a.entity = :entity");
        }
        if (action != null && !action.isBlank()) {
            jpql.append(" and a.action like :action");
        }
        if (from != null) {
            jpql.append(" and a.ts >= :from");
        }
        if (to != null) {
            jpql.append(" and a.ts <= :to");
        }
        jpql.append(" order by a.ts desc, a.id desc");
        return jpa.read(entityManager -> {
            var query = entityManager.createQuery(jpql.toString(), AuditLog.class);
            if (user != null && !user.isBlank()) {
                query.setParameter("user", Integer.parseInt(user.trim()));
            }
            if (entity != null && !entity.isBlank()) {
                query.setParameter("entity", entity);
            }
            if (action != null && !action.isBlank()) {
                query.setParameter("action", "%" + action.trim() + "%");
            }
            if (from != null) {
                query.setParameter("from", from);
            }
            if (to != null) {
                query.setParameter("to", to);
            }
            return query.setMaxResults(Math.max(1, Math.min(limit, 10_000)))
                    .getResultList().stream().map(AuditEntry::from).toList();
        });
    }

    public record AuditEntry(Long id, Instant ts, Integer userId, String action, String entity,
                             String entityId, String oldData, String newData, String ip, String host) {
        static AuditEntry from(AuditLog log) {
            return new AuditEntry(log.getId(), log.getTs(), log.getUserId(), log.getAction(),
                    log.getEntity(), log.getEntityId(), log.getOldData(), log.getNewData(),
                    log.getIp(), log.getHost());
        }
    }
}
