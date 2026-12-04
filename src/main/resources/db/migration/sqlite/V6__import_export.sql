-- V6: задания и шаблоны импорта, расписания экспорта.

CREATE TABLE import_job (
    job_id INTEGER PRIMARY KEY AUTOINCREMENT,
    entity TEXT NOT NULL,
    file_name TEXT,
    format TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending',
    total_rows INTEGER NOT NULL DEFAULT 0,
    processed_rows INTEGER NOT NULL DEFAULT 0,
    error_rows INTEGER NOT NULL DEFAULT 0,
    started_at TEXT,
    finished_at TEXT,
    error_text TEXT,
    created_by INTEGER,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT fk_import_job_user FOREIGN KEY (created_by) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_import_job_format CHECK (format IN ('csv', 'xlsx', 'json', 'sql')),
    CONSTRAINT chk_import_job_status CHECK (status IN ('pending', 'running', 'completed', 'failed', 'cancelled')),
    CONSTRAINT chk_import_job_counts CHECK (total_rows >= 0 AND processed_rows >= 0 AND error_rows >= 0)
);

CREATE INDEX idx_import_job_status ON import_job (status);
CREATE INDEX idx_import_job_created_at ON import_job (created_at);

CREATE TABLE import_template (
    template_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    entity TEXT NOT NULL,
    mapping TEXT NOT NULL,
    encoding TEXT NOT NULL DEFAULT 'UTF-8',
    delimiter TEXT NOT NULL DEFAULT ',',
    created_by INTEGER,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT uniq_import_template_name UNIQUE (name),
    CONSTRAINT fk_import_template_user FOREIGN KEY (created_by) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_import_template_delimiter CHECK (length(delimiter) > 0),
    CONSTRAINT chk_import_template_mapping CHECK (json_valid(mapping))
);

CREATE TABLE export_schedule (
    schedule_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    entity TEXT NOT NULL,
    format TEXT NOT NULL,
    filter_json TEXT,
    columns_json TEXT,
    interval_minutes INTEGER NOT NULL DEFAULT 1440,
    enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0, 1)),
    last_run_at TEXT,
    next_run_at TEXT,
    created_by INTEGER,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT uniq_export_schedule_name UNIQUE (name),
    CONSTRAINT fk_export_schedule_user FOREIGN KEY (created_by) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_export_schedule_format CHECK (format IN ('csv', 'xlsx', 'json', 'pdf')),
    CONSTRAINT chk_export_schedule_interval CHECK (interval_minutes > 0),
    CONSTRAINT chk_export_filter_json CHECK (filter_json IS NULL OR json_valid(filter_json)),
    CONSTRAINT chk_export_columns_json CHECK (columns_json IS NULL OR json_valid(columns_json))
);
