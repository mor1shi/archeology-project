package de.archaeo.repository;

import de.archaeo.domain.entity.AppUser;
import de.archaeo.domain.entity.Role;
import jakarta.persistence.EntityManager;

import java.util.Optional;

/** Запросы пользователей и ролей. Транзакциями управляет сервис. */
public final class UserRepository {
    public Optional<AppUser> findByLogin(EntityManager entityManager, String login) {
        return entityManager.createQuery("""
                        select distinct u from AppUser u
                        join fetch u.role r
                        left join fetch r.permissions
                        where lower(u.login) = lower(:login)
                        """, AppUser.class)
                .setParameter("login", login)
                .getResultList()
                .stream()
                .findFirst();
    }

    public Optional<AppUser> findById(EntityManager entityManager, int userId) {
        return entityManager.createQuery("""
                        select distinct u from AppUser u
                        join fetch u.role r
                        left join fetch r.permissions
                        where u.id = :id
                        """, AppUser.class)
                .setParameter("id", userId)
                .getResultList()
                .stream()
                .findFirst();
    }

    public Optional<Role> findRoleByCode(EntityManager entityManager, String code) {
        return entityManager.createQuery("""
                        select distinct r from Role r
                        left join fetch r.permissions
                        where r.code = :code
                        """, Role.class)
                .setParameter("code", code)
                .getResultList()
                .stream()
                .findFirst();
    }

    public boolean existsByLogin(EntityManager entityManager, String login) {
        Long count = entityManager.createQuery(
                        "select count(u) from AppUser u where lower(u.login) = lower(:login)", Long.class)
                .setParameter("login", login)
                .getSingleResult();
        return count != null && count > 0;
    }

    public AppUser create(EntityManager entityManager, AppUser user) {
        entityManager.persist(user);
        return user;
    }

    public AppUser save(EntityManager entityManager, AppUser user) {
        return entityManager.merge(user);
    }

    public long count(EntityManager entityManager) {
        Long count = entityManager.createQuery("select count(u) from AppUser u", Long.class).getSingleResult();
        return count == null ? 0 : count;
    }
}
