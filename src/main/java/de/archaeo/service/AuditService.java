package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.repository.AuditRepository;
import de.archaeo.security.ClientInfo;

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
}
