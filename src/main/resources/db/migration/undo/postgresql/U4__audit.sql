-- U4: откат журнала аудита и выданных ролей.
DROP TRIGGER IF EXISTS trg_audit_log_immutable ON audit_log;
DROP FUNCTION IF EXISTS forbid_audit_change();

DO $$
BEGIN
    EXECUTE 'REVOKE ALL ON ALL TABLES IN SCHEMA public FROM archaeo_app, archaeo_admin';
    EXECUTE 'REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM archaeo_app, archaeo_admin';
    EXECUTE 'REVOKE ALL ON audit_log FROM archaeo_audit';
    EXECUTE 'REVOKE USAGE ON SEQUENCE audit_log_audit_id_seq FROM archaeo_audit';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE SELECT, INSERT, UPDATE, DELETE ON TABLES FROM archaeo_app';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE USAGE, SELECT ON SEQUENCES FROM archaeo_app';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL PRIVILEGES ON TABLES FROM archaeo_admin';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL PRIVILEGES ON SEQUENCES FROM archaeo_admin';
EXCEPTION
    WHEN insufficient_privilege OR undefined_object THEN
        RAISE NOTICE 'Часть прав ролей archaeo_* уже отсутствует';
END;
$$;

DROP TABLE IF EXISTS audit_log;
