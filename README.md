# Археология Германии

Настольное приложение для каталога археологических памятников, раскопов,
артефактов, исследователей, эпох и коллекций. Java 21 + JavaFX 21, offline-first: все данные пишутся в локальную SQLite,
PostgreSQL используется как серверная БД для фоновой синхронизации. Миграции
Flyway, регистрация, фотографии, статичная карта на JavaFX Canvas, импорт/экспорт,
отчёты и админ-панель.

**Данные.** Памятники и артефакты загружены из Wikidata/SPARQL (Q-идентификаторы
сохранены, изображения — Wikimedia Commons). Демонстрационными остаются только
базовые учётные записи `admin`, `manager`, `operator`, `guest`.

## Статус

Версия 1.3.0: offline-first SQLite, регистрация, реальные данные Wikidata,
фотографии, статичная карта
без WebView и сетевых тайлов, фоновая синхронизация PostgreSQL, универсальный
CRUD, карточки и поиск, профиль/настройки, интеграции Wikidata/OSM/музей
с кешем, импорт/экспорт, машина состояний раскопов, отчёты, админ-панель,
резервные копии, 63 теста и jpackage app-image.

Полный отчёт: [`docs/REPORT.md`](docs/REPORT.md). Чек-лист SRS:
[`docs/SRS-CHECKLIST.md`](docs/SRS-CHECKLIST.md). Ограничения честно перечислены
в конце отчёта (Windows EXE/MSI, SystemTray, auto-update install, TestFX,
SQLCipher и др.).

### Демонстрационные учётные записи

Создаются идемпотентно при первом запуске выбранной БД.

| Логин | Пароль | Роль | Примечание |
|---|---|---|---|
| `admin` | `admin` | Администратор | полный доступ |
| `manager` | `manager` | Менеджер | полный CRUD, импорт/экспорт, синхронизация |
| `operator` | `operator` | Оператор | просмотр/создание/изменение, без удаления |
| `guest` | `guest` | Гость | только чтение |

Пароли хранятся только как Argon2id-хэши; минимальная длина нового пароля — 4
символа. Пять неудачных попыток блокируют учётную запись на 5 минут; события
входа и изменения данных пишутся в аудит. Самостоятельная регистрация создаёт
роль `guest` по умолчанию; настройки и одобрение — в админке.

## Требования

- JDK 21 (`JAVA_HOME`; проверено на OpenJDK 21.0.13).
- Maven не обязателен: в репозитории `mvnw` (3.9.9).
- PostgreSQL 16+ — опционально, только для фоновой синхронизации.
- Для PG-тестов нужны `initdb`/`pg_ctl` в `PATH`; Docker не обязателен.
- Для Linux app-image нужен `jpackage` из JDK 21; на Void Linux без `jmods`
  используется `--runtime-image` на установленный JDK.

## IntelliJ IDEA

Готовые конфигурации: `.run/Archaeo SQLite.run.xml` и
`.run/Archaeo PostgreSQL.run.xml`; подробная инструкция —
[`project-guide/ide-intellij.md`](project-guide/ide-intellij.md).

## Быстрый старт (SQLite, без сервера)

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

## Синхронизация с PostgreSQL (опционально)

```bash
docker compose up -d
# В приложении: Настройки → Сервер PostgreSQL (только admin)
# хост=localhost, порт=5432, база=archeology_db,
# схема=archaeo, пользователь=postgres, пароль=2
# Схема и миграции создаются автоматически после «Проверить связь».
./mvnw javafx:run
```

Приложение всегда работает с локальной SQLite. При наличии сервера очередь
`sync_queue` автоматически отправляется в PostgreSQL (проверка каждые 10 минут
и по кнопке). При недоступном сервере данные не теряются. Пароль сервера
хранится в AES-GCM; в логах маскируется.

## Возможности

- **Вход и RBAC**: cover-баннер, регистрация, показ пароля, темы, RU/EN,
  блокировка, аудит, сессии.
- **Каталог**: карточки памятников и артефактов с поиском, фильтрами,
  пагинацией, детальной карточкой и историей; изображения Wikidata/Commons
  загружаются асинхронно с User-Agent и fallback-плейсхолдером.
- **CRUD**: универсальная форма+таблица для памятников, раскопов, артефактов,
  исследователей, эпох, коллекций; корзина, восстановление, аудит old/new JSON.
- **Профиль**: аватар, данные, смена пароля, активные сессии, статистика,
  журнал уведомлений.
- **Настройки**: тема, язык, переназначаемые горячие клавиши, типы уведомлений,
  сервер PostgreSQL и параметры синхронизации.
- **Интеграции**: Wikidata (поиск/карточка/SPARQL), OSM (Nominatim/Overpass),
  демо-музей и Europeana (при ключе); дисковый кеш с TTL/stale, статистика,
  инвалидация, API-ключи AES-GCM.
- **Карта**: статичная векторная карта Германии на JavaFX Canvas (Natural Earth),
  16 земель, сетка, города, кластеры, фильтры, выбор точки; работает без сети.
- **Импорт/экспорт**: мастер из 5 шагов (CSV/XLSX/JSON/SQL), транзакция с
  откатом, skip/update/error, отчёт ошибок; CSV/XLSX/JSON/PDF экспорт,
  расписания автоэкспорта.
- **Раскопы**: `new → in_progress → completed`, проверки года/площади/артефакта,
  возврат только manager/admin; триггеры в обеих СУБД.
- **Отчёты**: сводка, графики по эпохам/регионам/годам/материалам/исследователям,
  PDF/CSV.
- **Админ-панель**: дашборд, пользователи/роли/сброс пароля/сессии, API, кеш,
  аудит и файл логов, корзина, backup/verify/rotation, БД, обновления.
- **Надёжность**: JSON-логи с маскированием email, планировщик кеша/backup/
  автоэкспорта, проверка восстановления SQLite.

## Тесты и качество

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21
./mvnw clean verify
```

- SQLite и PostgreSQL: полный цикл V1–V17, ограничения, FTS5, аудит, машина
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

Скрипт создаёт `installer/build/Archaeo`, portable tar.gz и использует
иконку `src/main/resources/images/app-icon.png`. Тихая установка Linux:

```bash
tar -xzf installer/build/Archaeo-linux-portable.tar.gz -C /tmp/archaeo
/tmp/archaeo/install-linux.sh
```

Windows EXE/MSI и portable ZIP собираются скриптом
`installer/build-windows.ps1` на Windows + WiX; GitHub Actions workflow
`.github/workflows/build-installers.yml` собирает обе платформы.
Тихая установка: `Archaeo-1.3.0.exe /quiet` или
`msiexec /i Archaeo-1.3.0.msi /qn`.
Docker-коробка PostgreSQL: `docker compose up -d` (см. `docker/README.md`).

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
  fxml/ css/ i18n/ images/
  db/migration/{postgresql,sqlite}/V1..V17
  db/migration/undo/{postgresql,sqlite}/U1..U17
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
