-- V2: роли, права, пользователи и сессии.

CREATE TABLE role (
    role_id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL,
    name_ru TEXT NOT NULL,
    name_en TEXT NOT NULL,
    description TEXT,
    CONSTRAINT uniq_role_code UNIQUE (code),
    CONSTRAINT chk_role_code CHECK (length(trim(code)) > 0)
);

CREATE TABLE permission (
    permission_id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL,
    description TEXT,
    CONSTRAINT uniq_permission_code UNIQUE (code)
);

CREATE TABLE app_user (
    user_id INTEGER PRIMARY KEY AUTOINCREMENT,
    login TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    email TEXT,
    role_id INTEGER NOT NULL,
    is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1)),
    is_blocked INTEGER NOT NULL DEFAULT 0 CHECK (is_blocked IN (0, 1)),
    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
    locked_until TEXT,
    totp_secret_enc TEXT,
    totp_enabled INTEGER NOT NULL DEFAULT 0 CHECK (totp_enabled IN (0, 1)),
    must_change_password INTEGER NOT NULL DEFAULT 1 CHECK (must_change_password IN (0, 1)),
    researcher_id INTEGER,
    avatar_path TEXT,
    full_name TEXT,
    about TEXT,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    last_login_at TEXT,
    CONSTRAINT uniq_app_user_login UNIQUE (login),
    CONSTRAINT uniq_app_user_email UNIQUE (email),
    CONSTRAINT fk_app_user_role FOREIGN KEY (role_id) REFERENCES role (role_id),
    CONSTRAINT fk_app_user_researcher FOREIGN KEY (researcher_id) REFERENCES researcher (researcher_id) ON DELETE SET NULL,
    CONSTRAINT chk_app_user_login CHECK (length(trim(login)) > 0)
);

CREATE TABLE role_permission (
    role_id INTEGER NOT NULL,
    permission_id INTEGER NOT NULL,
    CONSTRAINT pk_role_permission PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES role (role_id) ON DELETE CASCADE,
    CONSTRAINT fk_role_permission_permission FOREIGN KEY (permission_id) REFERENCES permission (permission_id) ON DELETE CASCADE
);

CREATE TABLE user_session (
    session_id TEXT NOT NULL,
    user_id INTEGER NOT NULL,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    last_seen_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    expires_at TEXT NOT NULL,
    ip TEXT,
    user_agent TEXT,
    revoked_at TEXT,
    CONSTRAINT pk_user_session PRIMARY KEY (session_id),
    CONSTRAINT fk_user_session_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_user_session_expiry CHECK (expires_at > created_at)
);

CREATE INDEX idx_app_user_role_id ON app_user (role_id);
CREATE INDEX idx_app_user_researcher_id ON app_user (researcher_id);
CREATE INDEX idx_user_session_user_id ON user_session (user_id);
CREATE INDEX idx_role_permission_permission_id ON role_permission (permission_id);

INSERT INTO role (code, name_ru, name_en, description) VALUES
('guest', 'Гость', 'Guest', 'Просмотр локального каталога без изменения данных.'),
('operator', 'Оператор', 'Operator', 'Просмотр, создание и редактирование предметных записей.'),
('manager', 'Менеджер', 'Manager', 'Полный CRUD, импорт/экспорт и синхронизация.'),
('admin', 'Администратор', 'Administrator', 'Управление пользователями, кешем, журналами и настройками.');

INSERT INTO permission (code, description) VALUES
('entity.epoch.create', 'Создание эпохи'),
('entity.epoch.read', 'Просмотр эпох'),
('entity.epoch.update', 'Изменение эпохи'),
('entity.epoch.delete', 'Удаление эпохи в корзину'),
('entity.epoch.restore', 'Восстановление эпохи'),
('entity.researcher.create', 'Создание исследователя'),
('entity.researcher.read', 'Просмотр исследователей'),
('entity.researcher.update', 'Изменение исследователя'),
('entity.researcher.delete', 'Удаление исследователя в корзину'),
('entity.researcher.restore', 'Восстановление исследователя'),
('entity.collection.create', 'Создание коллекции'),
('entity.collection.read', 'Просмотр коллекций'),
('entity.collection.update', 'Изменение коллекции'),
('entity.collection.delete', 'Удаление коллекции в корзину'),
('entity.collection.restore', 'Восстановление коллекции'),
('entity.monument.create', 'Создание памятника'),
('entity.monument.read', 'Просмотр памятников'),
('entity.monument.update', 'Изменение памятника'),
('entity.monument.delete', 'Удаление памятника в корзину'),
('entity.monument.restore', 'Восстановление памятника'),
('entity.excavation.create', 'Создание раскопа'),
('entity.excavation.read', 'Просмотр раскопов'),
('entity.excavation.update', 'Изменение раскопа'),
('entity.excavation.delete', 'Удаление раскопа в корзину'),
('entity.excavation.restore', 'Восстановление раскопа'),
('entity.excavation_member.create', 'Добавление участника раскопа'),
('entity.excavation_member.read', 'Просмотр состава раскопа'),
('entity.excavation_member.update', 'Изменение роли участника'),
('entity.excavation_member.delete', 'Удаление участника раскопа'),
('entity.excavation_member.restore', 'Восстановление участника раскопа'),
('entity.artifact.create', 'Создание артефакта'),
('entity.artifact.read', 'Просмотр артефактов'),
('entity.artifact.update', 'Изменение артефакта'),
('entity.artifact.delete', 'Удаление артефакта в корзину'),
('entity.artifact.restore', 'Восстановление артефакта'),
('import', 'Импорт данных из файлов'),
('export', 'Экспорт данных в файлы'),
('api.sync', 'Синхронизация с внешними API'),
('admin.panel', 'Доступ к административной панели'),
('users.manage', 'Управление пользователями и ролями'),
('cache.manage', 'Управление кешем API'),
('logs.view', 'Просмотр журналов и аудита');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM role r
JOIN permission p ON TRUE
WHERE r.code = 'guest'
  AND p.code LIKE 'entity.%.read';

INSERT INTO role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM role r
JOIN permission p ON TRUE
WHERE r.code = 'operator'
  AND (p.code LIKE 'entity.%.read'
       OR p.code LIKE 'entity.%.create'
       OR p.code LIKE 'entity.%.update'
       OR p.code = 'export');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM role r
JOIN permission p ON TRUE
WHERE r.code = 'manager'
  AND (p.code LIKE 'entity.%'
       OR p.code IN ('import', 'export', 'api.sync'));

INSERT INTO role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM role r
JOIN permission p ON TRUE
WHERE r.code = 'admin';

-- Демонстрационные пользователи создаются идемпотентно на старте приложения
-- (DemoAccountInitializer), чтобы хэши Argon2 вычислялись актуальной
-- реализацией и не хранились в SQL.
