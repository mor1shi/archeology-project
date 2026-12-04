-- V4: неизменяемый журнал аудита.

CREATE TABLE audit_log (
    audit_id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    user_id INTEGER,
    action TEXT NOT NULL,
    entity TEXT,
    entity_id TEXT,
    old_data TEXT,
    new_data TEXT,
    ip TEXT,
    host TEXT,
    CONSTRAINT chk_audit_action CHECK (length(trim(action)) > 0)
);

CREATE INDEX idx_audit_log_ts ON audit_log (ts);
CREATE INDEX idx_audit_log_user_id ON audit_log (user_id);
CREATE INDEX idx_audit_log_entity ON audit_log (entity, entity_id);

CREATE TRIGGER trg_audit_log_no_update
    BEFORE UPDATE ON audit_log
BEGIN
    SELECT RAISE(ABORT, 'audit_log неизменяем: UPDATE запрещён');
END;

CREATE TRIGGER trg_audit_log_no_delete
    BEFORE DELETE ON audit_log
BEGIN
    SELECT RAISE(ABORT, 'audit_log неизменяем: DELETE запрещён');
END;
