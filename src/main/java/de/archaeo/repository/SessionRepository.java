package de.archaeo.repository;

import de.archaeo.domain.entity.UserSession;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.Optional;

/** Сессии пользователей. */
public final class SessionRepository {
    public void create(EntityManager entityManager, UserSession session) {
        entityManager.persist(session);
    }

    public Optional<UserSession> findById(EntityManager entityManager, String sessionId) {
        return Optional.ofNullable(entityManager.find(UserSession.class, sessionId));
    }

    public void revoke(EntityManager entityManager, String sessionId, Instant at) {
        findById(entityManager, sessionId).ifPresent(session -> {
            if (session.getRevokedAt() == null) {
                session.setRevokedAt(at);
            }
        });
    }

    public long countActive(EntityManager entityManager, int userId, Instant now) {
        Long count = entityManager.createQuery("""
                        select count(s) from UserSession s
                        where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now
                        """, Long.class)
                .setParameter("userId", userId)
                .setParameter("now", now)
                .getSingleResult();
        return count == null ? 0 : count;
    }
}
