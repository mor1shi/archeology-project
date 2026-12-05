package de.archaeo.db;

import de.archaeo.domain.entity.AppUser;
import de.archaeo.domain.entity.AuditLog;
import de.archaeo.domain.entity.Permission;
import de.archaeo.domain.entity.Role;
import de.archaeo.domain.entity.UserSession;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.util.List;
import java.util.function.Function;

/**
 * JPA/Hibernate-фабрика для одной СУБД.
 *
 * <p>Схема создаётся только Flyway; Hibernate работает с готовыми таблицами
 * ({@code hbm2ddl.auto=none}). Для SQLite пул приложения настроен на ISO-8601
 * TEXT-время, поэтому {@link java.time.Instant} корректно читается и пишется
 * в обеих СУБД.</p>
 */
public final class JpaFactory implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(JpaFactory.class);

    private final DatabaseKind kind;
    private final SessionFactory sessionFactory;

    public JpaFactory(DataSource dataSource, DatabaseKind kind) {
        this.kind = kind;
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.datasource", dataSource)
                .applySetting("hibernate.dialect", dialect(kind))
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .applySetting("hibernate.jdbc.time_zone", "UTC")
                .applySetting("hibernate.show_sql", "false")
                .applySetting("hibernate.format_sql", "false")
                .applySetting("hibernate.max_fetch_depth", "3")
                .applySetting("hibernate.connection.autocommit", "false")
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            List.of(Role.class, Permission.class, AppUser.class, UserSession.class, AuditLog.class)
                    .forEach(sources::addAnnotatedClass);
            this.sessionFactory = sources.buildMetadata().buildSessionFactory();
            log.info("JPA инициализирована для {}", kind.displayName());
        } catch (RuntimeException e) {
            StandardServiceRegistryBuilder.destroy(registry);
            throw new IllegalStateException("Не удалось инициализировать JPA для " + kind.displayName(), e);
        }
    }

    private static String dialect(DatabaseKind kind) {
        return switch (kind) {
            case POSTGRES -> "org.hibernate.dialect.PostgreSQLDialect";
            case SQLITE -> "org.hibernate.community.dialect.SQLiteDialect";
        };
    }

    public <T> T read(Function<EntityManager, T> work) {
        try (EntityManager entityManager = sessionFactory.createEntityManager()) {
            return work.apply(entityManager);
        }
    }

    public <T> T write(Function<EntityManager, T> work) {
        try (EntityManager entityManager = sessionFactory.createEntityManager()) {
            EntityTransaction transaction = entityManager.getTransaction();
            transaction.begin();
            try {
                T result = work.apply(entityManager);
                transaction.commit();
                return result;
            } catch (RuntimeException e) {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                throw e;
            }
        }
    }

    public EntityManagerFactory entityManagerFactory() {
        return sessionFactory;
    }

    public DatabaseKind kind() {
        return kind;
    }

    @Override
    public void close() {
        sessionFactory.close();
        log.info("JPA для {} закрыта", kind.displayName());
    }
}
