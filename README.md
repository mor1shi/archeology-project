# Археология Германии

Настольное приложение для каталога археологических памятников, раскопов,
артефактов, исследователей, эпох и коллекций. Java 21 + JavaFX 21, две СУБД:
локальная SQLite и серверная PostgreSQL, миграции Flyway, офлайн-очередь
изменений, Leaflet-карта, импорт/экспорт, отчёты и админ-панель.

**Учебный проект.** Все предметные данные и учётные записи — синтетические;
они не описывают реальные археологические объекты.

## Статус

Реализованы этапы 1–12: схема БД и миграции, вход/RBAC/темы, универсальный
CRUD, карточки и поиск, профиль/2FA/настройки, интеграции Wikidata/OSM/музей
с кешем, очередь синхронизации, Leaflet-карта с тайловым кешем, импорт/экспорт,
машина состояний раскопов, отчёты, админ-панель, резервные копии, тесты,
бенчмарк, ER-диаграмма и jpackage app-image.

Полный отчёт: [`docs/REPORT.md`](docs/REPORT.md). Чек-лист SRS:
[`docs/SRS-CHECKLIST.md`](docs/SRS-CHECKLIST.md). Ограничения честно перечислены
в конце отчёта (Windows EXE/MSI, SystemTray, auto-update install, TestFX,
SQLCipher и др.).

### Демонстрационные учётные записи

Создаются идемпотентно при первом запуске выбранной БД.

| Логин | Пароль | Роль | Примечание |
|---|---|---|---|
| `admin` | `Admin#2026` | Администратор | принудительная смена при первом входе |
| `manager` | `Manager#2026` | Менеджер | полный CRUD, импорт/экспорт, синхронизация |
| `operator` | `Operator#2026` | Оператор | просмотр/создание/изменение, без удаления |
| `guest` | `Guest#2026` | Гость | только чтение |

Пароли хранятся только как Argon2id-хэши. Пять неудачных попыток блокируют
учётную запись на 5 минут; события входа и изменения данных пишутся в аудит.

## Требования

- JDK 21 (`JAVA_HOME`; проверено на OpenJDK 21.0.13).
- Maven не обязателен: в репозитории `mvnw` (3.9.9).
- PostgreSQL 16+ — только для `online`; для разработки есть `docker-compose.yml`.
- Для PG-тестов нужны `initdb`/`pg_ctl` в `PATH`; Docker не обязателен.
- Для Linux app-image нужен `jpackage` из JDK 21; на Void Linux без `jmods`
  используется `--runtime-image` на установленный JDK.

## IntelliJ IDEA

Готовые конфигурации: `.run/Archaeo SQLite.run.xml` и
`.run/Archaeo PostgreSQL.run.xml`; подробная инструкция —
[`project-guide/ide-intellij.md`](project-guide/ide-intellij.md).

## Быстрый старт (SQLite / standalone)

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21
./mvnw javafx:run
```

Создаётся `~/.archaeo/archaeo.db` (WAL, `foreign_keys=ON`). Каталог данных
меняется через `ARCHAEO_DATA_DIR` или `config.properties`.

Проверка миграций без JavaFX:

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

Мигрируются и PostgreSQL, и локальная SQLite-реплика. Если сервер недоступен,
приложение не падает: работает на SQLite, показывает офлайн-статус и копит
изменения в `sync_queue`; отправка — на экране «Синхронизация».

## Возможности

- **Вход и RBAC**: cover-баннер, валидация, Online/Standalone, health-индикатор,
  темы, RU/EN, блокировка, аудит, сессии, TOTP.
- **Каталог**: карточки памятников с поиском (FTS5/SQLite, ILIKE/PG), чипами
  фильтров, сохранёнными фильтрами, пагинацией, детальной карточкой и историей.
- **CRUD**: универсальная форма+таблица для памятников, раскопов, артефактов,
  исследователей, эпох, коллекций; корзина, восстановление, аудит old/new JSON.
- **Профиль**: аватар, данные, смена пароля, 2FA с QR, активные сессии, статистика,
  журнал уведомлений.
- **Настройки**: тема, язык, переназначаемые горячие клавиши, типы уведомлений.
- **Интеграции**: Wikidata (поиск/карточка/SPARQL), OSM (Nominatim/Overpass),
  демо-музей и Europeana (при ключе); дисковый кеш с TTL/stale, статистика,
  инвалидация, API-ключи AES-GCM.
- **Карта**: локальный Leaflet, кластеры, фильтры, тайлы OSM с дисковым кешем,
  клик по маркеру открывает карточку.
- **Импорт/экспорт**: мастер из 5 шагов (CSV/XLSX/JSON/SQL), транзакция с
  откатом, skip/update/error, отчёт ошибок; CSV/XLSX/JSON/PDF экспорт,
  расписания автоэкспорта.
- **Раскопы**: `new → in_progress → completed`, проверки года/площади/артефакта,
  возврат только manager/admin; триггеры в обеих СУБД.
- **Отчёты**: сводка, графики по эпохам/регионам/годам/материалам/исследователям,
  PDF/CSV.
- **Админ-панель**: дашборд, пользователи/роли/сброс пароля/сессии, API, кеш,
  аудит и файл логов, корзина, backup/verify/rotation, БД, обновления; TOTP-гейт.
- **Надёжность**: JSON-логи с маскированием email, планировщик кеша/backup/
  автоэкспорта, проверка восстановления SQLite.

## Тесты и качество

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21
./mvnw clean verify
```

- SQLite и PostgreSQL: полный цикл V1–V9, ограничения, FTS5, аудит, машина
  состояний, откат через U1–U9 и повторный накат.
- Сервисы: CRUD/поиск/корзина/аудит, импорт с откатом и дублями, workflow,
  кеш, сохранённые фильтры, уведомления, отчёты, очередь синхронизации.
- Итог: **38 тестов, 0 ошибок** (`mvn clean verify`).
- JaCoCo report: `target/site/jacoco/index.html`.
- Бенчмарк и EXPLAIN: [`docs/EXPLAIN.md`](docs/EXPLAIN.md),
  [`docs/benchmarks-sqlite.txt`](docs/benchmarks-sqlite.txt); 100 000 записей,
  SQLite FTS avg 40.6 мс, PG search 67.3 мс (без `pg_trgm`), фильтр 13.9 мс.

## Сборка установщика

```bash
bash installer/build-linux.sh     # app-image + portable tar.gz
```

Скрипт создаёт `installer/build/Archaeo` и архив. Windows-заготовка:
`installer/build-windows.ps1` (EXE/MSI, требует Windows + WiX; на Linux не
запускалась). Быстрый бэкап: `scripts/backup-sqlite.sh`, `scripts/backup.ps1`.

## Конфигурация

Слои: `src/main/resources/application.properties` → внешний
`./config.properties` → `-Darchaeo.<key>=...` → env `ARCHAEO_*`.
Пароли в git не хранятся. Пример: `config.properties.example`.

Основные переменные: `ARCHAEO_DB_MODE`, `ARCHAEO_PG_URL`, `ARCHAEO_PG_USER`,
`ARCHAEO_PG_PASSWORD`, `ARCHAEO_SQLITE_FILE`, `ARCHAEO_DATA_DIR`,
`ARCHAEO_LOGS_DIR`, `ARCHAEO_DEMO_DATA`, `ARCHAEO_SECRET_KEY`.

## Структура

```
src/main/java/de/archaeo/
  App.java, AppContext.java
  config/ db/ domain/{entity,enums,dto,meta}/
  repository/ security/ service/ integration/
  ui/ (LoginController, MainController, CrudView, MonumentsView,
       MonumentDetailView, ProfileView, SettingsView, MapView,
       ReportsView, ImportExportView, SyncView, AdminView, dialogs)
  util/ (MaskingMessageConverter)
src/main/resources/
  fxml/ css/ i18n/ images/ web/leaflet/
  db/migration/{postgresql,sqlite}/V1..V9
  db/migration/undo/{postgresql,sqlite}/U1..U9
docs/  REPORT.md, SRS-CHECKLIST.md, EXPLAIN.md, API.md, openapi.yaml,
       ER-chen.png, DECISIONS.md, DB.md, samples/, report_assets/
installer/ build-linux.sh, build-windows.ps1
scripts/ check-db.sh, benchmark-sqlite.py, backup-sqlite.sh, backup.ps1
```

## Документация

- [`docs/REPORT.md`](docs/REPORT.md) — отчёт по этапам и ограничения.
- [`docs/SRS-CHECKLIST.md`](docs/SRS-CHECKLIST.md) — MIN/REC и 65% REC.
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — архитектурные решения.
- [`docs/DB.md`](docs/DB.md) — схема, миграции, поиск, откат.
- [`docs/API.md`](docs/API.md) — Wikidata/OSM/музей, кеш, лицензии.
- [`docs/EXPLAIN.md`](docs/EXPLAIN.md) — планы запросов и benchmark.
- [`docs/ER-chen.png`](docs/ER-chen.png) — ER в нотации Чена.
