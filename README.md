# Археология Германии

Настольное приложение для каталога археологических памятников, раскопов,
артефактов, исследователей, эпох и коллекций. Java 21 + JavaFX 21, две СУБД:
локальная SQLite и серверная PostgreSQL, миграции Flyway, офлайн-очередь
изменений.

## Текущий статус

**Этап 1 завершён:** каркас Maven-проекта, конфигурация, пулы HikariCP,
миграции V1–V8 для PostgreSQL и SQLite, сид-данные, собственный откат версий,
интеграционные тесты схемы на обеих СУБД.

**Этап 2 завершён:** светлая и тёмная темы по палитре баннера, экран входа по
макету (cover-баннер, валидация, показ пароля, «Запомнить меня», выбор режима
БД и индикатор доступности), главное окно с сайдбаром, RBAC, Argon2id,
блокировка после 5 неудач, аудит входов, сессии, смена пароля, TOTP-шаг и
демонстрационные учётные записи. Язык RU/EN переключается без перезапуска.

Следующий этап — универсальный CRUD, мягкое удаление, корзина и аудит
изменений.

### Демонстрационные учётные записи

Создаются идемпотентно при первом запуске (SQLite или PostgreSQL — в
зависимости от активного режима). Данные синтетические.

| Логин | Пароль | Роль | Примечание |
|---|---|---|---|
| `admin` | `Admin#2026` | Администратор | принудительная смена пароля при первом входе |
| `manager` | `Manager#2026` | Менеджер | полный CRUD, импорт/экспорт, синхронизация |
| `operator` | `Operator#2026` | Оператор | просмотр и редактирование, без удаления |
| `guest` | `Guest#2026` | Гость | только просмотр |

Пароли хранятся только как Argon2id-хэши. После пяти неудачных попыток
учётная запись блокируется на пять минут; события пишутся в `audit_log`.

## Требования

- JDK 21 (проверено на OpenJDK 21.0.x).
- Maven не обязателен: в репозитории есть `mvnw` (Maven 3.9.9).
- PostgreSQL 16+ — только для режима `online`. Для разработки есть
  `docker-compose.yml`.
- Для интеграционных тестов PostgreSQL нужны `initdb` и `pg_ctl` в `PATH`
  (пакет `postgresql`). Если их нет, PG-тесты пропускаются, SQLite-тесты
  выполняются всегда.

## Быстрый старт (автономный режим)

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21   # путь к JDK 21
./mvnw javafx:run
```

По умолчанию создаётся `~/.archaeo/archaeo.db` (SQLite, WAL, внешние ключи).
Каталог данных можно изменить через `ARCHAEO_DATA_DIR` или `config.properties`.

Проверка миграций без запуска JavaFX:

```bash
./mvnw -q compile
./scripts/check-db.sh
```

## Онлайн-режим (PostgreSQL)

```bash
docker compose up -d
export ARCHAEO_DB_MODE=online
export ARCHAEO_PG_URL='jdbc:postgresql://localhost:5432/archaeo'
export ARCHAEO_PG_USER=archaeo
export ARCHAEO_PG_PASSWORD=archaeo_dev
./mvnw javafx:run
```

В онлайн-режиме приложение мигрирует и PostgreSQL, и локальную SQLite-реплику.
Если сервер недоступен, запуск не блокируется: приложение сообщает об офлайне
и продолжает работать с SQLite.

## Конфигурация

Порядок наложения (последний побеждает):

1. `src/main/resources/application.properties`;
2. внешний `./config.properties` (или путь из `ARCHAEO_CONFIG` / `-Darchaeo.config`);
3. системные свойства `-Darchaeo.<key>=...`;
4. переменные окружения `ARCHAEO_*`.

Пароли не хранятся в git. Пример переменных — в `config.properties.example`.
Поддерживаемые переменные: `ARCHAEO_DB_MODE`, `ARCHAEO_PG_URL`,
`ARCHAEO_PG_USER`, `ARCHAEO_PG_PASSWORD`, `ARCHAEO_PG_POOL_MAX`,
`ARCHAEO_PG_POOL_MIN_IDLE`, `ARCHAEO_PG_CONNECTION_TIMEOUT_MS`,
`ARCHAEO_PG_VALIDATION_TIMEOUT_MS`, `ARCHAEO_SQLITE_FILE`,
`ARCHAEO_SQLITE_POOL_MAX`, `ARCHAEO_SQLITE_BUSY_TIMEOUT_MS`,
`ARCHAEO_DATA_DIR`, `ARCHAEO_LOGS_DIR`, `ARCHAEO_DEMO_DATA`.

## Тесты

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21
./mvnw test
```

- SQLite: временный файл, полный цикл V1–V8, ограничения, FTS5, аудит,
  машина состояний раскопа, откат до V7 и до нуля с повторным накатом.
- PostgreSQL: временный кластер через `initdb`/`pg_ctl` на свободном порту,
  те же проверки, а также JPA-аутентификация и запись настроек. Docker не
  обязателен.
- Безопасность: Argon2id, политика пароля, блокировка после 5 неудач, аудит,
  сессии, TOTP, AES-GCM-хранилище секретов, RBAC.
- `Testcontainers` подключён как зависимость для CI; локальный helper выбран
  потому, что на машине разработчика Docker может отсутствовать.
- Всего на этапе 2: **25 тестов, 0 ошибок** (`mvn clean verify`).

## Интерфейс

- **Экран входа**: cover-баннер `banner.png`, карточка с мгновенной
  валидацией, показом пароля, «Запомнить меня», сегментированным выбором
  Online/Standalone, индикатором доступности БД и переключением языка/темы.
- **Главное окно**: сайдбар с RBAC (пункт «Администрирование» виден только
  администратору), сворачивание до иконок, статус БД, выход, тема, язык.
- **Профиль**: данные пользователя, роль, дата регистрации, последний вход,
  сессия, смена пароля; полный профиль — этап 5.
- Светлая и тёмная темы переключаются без перезапуска. Палитра взята из
  `banner.png`: бумага, камень, охра, терракота, оливково-зелёный.
- Скриншоты этапа: `docs/report_assets/stage2/`.

## Структура

```
src/main/java/de/archaeo/
  App.java, AppContext.java, DbCheck.java
  config/       AppConfig, DbMode
  db/           DataSourceFactory, JpaFactory, MigrationService, SqlScript
  domain/       entity/ (Role, Permission, AppUser, UserSession, AuditLog)
  repository/   UserRepository, SessionRepository, AuditRepository
  security/     PasswordHasher, PasswordPolicy, TotpService, SecretVault,
                AuthSession, PermissionGuard, LoginOutcome
  service/      AuthService, DemoAccountInitializer, SettingsService, AuditService
  ui/           LoginController, MainController, PasswordChangeDialog,
                ThemeManager, WindowState, NavItem
src/main/resources/
  fxml/, css/, i18n/, images/
  db/migration/postgresql/V1..V8
  db/migration/sqlite/V1..V8
  db/migration/undo/{postgresql,sqlite}/U1..U8
  application.properties, logback.xml
docs/           DECISIONS.md, DB.md, design/, report_assets/
scripts/        check-db.sh
```

## Данные

Все предметные записи в миграциях — **учебные и синтетические**; они не
описывают реальные археологические объекты. Демонстрационные учётные записи
создаются идемпотентно при первом запуске, чтобы хэши Argon2 вычислялись
актуальной реализацией, а не хранились в SQL.
