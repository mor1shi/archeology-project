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

Версия 1.4.0: offline-first SQLite, регистрация, реальные данные Wikidata,
фотографии, статичная карта
без WebView и сетевых тайлов, фоновая синхронизация PostgreSQL, универсальный
CRUD, карточки и поиск, профиль/настройки, интеграции Wikidata/OSM/музей
с кешем, импорт/экспорт, машина состояний раскопов, отчёты, админ-панель,
резервные копии, кэш изображений, стабильные аватары, версионируемый JSON-экспорт,
режим импорта MERGE, 65 тестов и jpackage app-image для Linux/Windows.

Полный отчёт и чек-лист SRS ведутся отдельно и в репозиторий не входят.
Ограничения перечислены в отчёте (Windows EXE/MSI, SystemTray, auto-update
install, TestFX, SQLCipher и др.).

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

## Интерфейс

| Вход | Каталог памятников |
|---|---|
| <img src="assets/readme/01-login.png" width="430"> | <img src="assets/readme/02-monuments.png" width="430"> |
| Авторизация, RU/EN, светлая/тёмная темы, регистрация | Поиск, фильтры, карточки, пагинация, бейджи SQLite/PostgreSQL |

| Карточка памятника | Артефакты |
|---|---|
| <img src="assets/readme/12-monument-detail.png" width="430"> | <img src="assets/readme/03-artifacts.png" width="430"> |
| Описание, раскопы, артефакты, карта, фото, история | Каталог находок, изображения, фильтры и переход в таблицу |

| Импорт/экспорт | Администрирование |
|---|---|
| <img src="assets/readme/07-import-export.png" width="430"> | <img src="assets/readme/09-admin.png" width="430"> |
| CSV/XLSX/JSON/SQL, мастер сопоставления, отчёт ошибок, расписания | Дашборд, пользователи, API, кеш, логи, корзина, backup, БД |

| Карта | Отчёты |
|---|---|
| <img src="assets/readme/05-map.png" width="430"> | <img src="assets/readme/06-reports.png" width="430"> |
| Статичная карта Германии без сети, кластеры и фильтры | Сводка и графики, экспорт PDF/CSV |

Дополнительные снимки: `assets/readme/` (раскопы, синхронизация,
пользователи, профиль, настройки, мастер импорта, диалог экспорта).

## Установка

### 1. Клиент Linux

Готовый portable-архив:

```bash
tar -xzf installer/build/Archaeo-linux-portable.tar.gz -C /tmp/archaeo
/tmp/archaeo/install-linux.sh
archaeo
```

Скрипт устанавливает приложение в `~/.local/opt/Archaeo`, создаёт команду
`archaeo` и ярлык в меню. На рабочем столе проекта уже создан ярлык
`~/Рабочий стол/archaeo.desktop`.

Если архива нет:

```bash
JAVA_HOME=/usr/lib/jvm/openjdk21 bash installer/build-linux.sh
```

### 2. Клиент Windows

На Windows с JDK 21 и WiX Toolset:

```powershell
.\installer\build-windows.ps1
```

Либо взять артефакты GitHub Actions (`Archaeo-windows`):
`Archaeo-1.4.0.exe`, `Archaeo-1.4.0.msi`, `Archaeo-windows-portable.zip`.
Portable-установка без прав администратора:

```powershell
.\install-windows.ps1 -Silent
```

Тихая установка EXE/MSI:

```cmd
Archaeo-1.4.0.exe /quiet
msiexec /i Archaeo-1.4.0.msi /qn
```

Клиент всегда работает с локальной SQLite, поэтому сервер для запуска не
обязателен.

### 3. Серверная часть (Docker)

```bash
docker compose up -d
```

По умолчанию: `localhost:5432`, БД `archeology_db`, пользователь `postgres`,
пароль `2`, схема приложения `archaeo`. Данные хранятся в volume
`archaeo-pgdata`; миграции V1–V17 применяются приложением автоматически.

В приложении под администратором: **Настройки → Сервер PostgreSQL**, указать
те же параметры и нажать **«Проверить связь»**. Затем включить синхронизацию.
Остановить сервер без удаления данных: `docker compose down`; удалить вместе
с данными: `docker compose down -v`.

### 4. Запуск из исходников и проверка

```bash
export JAVA_HOME=/usr/lib/jvm/openjdk21
./mvnw javafx:run
./mvnw clean verify
```

Данные клиента: `~/.archaeo/archaeo.db`; кеш изображений:
`~/.archaeo/cache/images`; логи: `~/.archaeo/logs`.

## Требования

- JDK 21 (`JAVA_HOME`; проверено на OpenJDK 21.0.13).
- Maven не обязателен: в репозитории `mvnw` (3.9.9).
- PostgreSQL 16+ — опционально, только для фоновой синхронизации.
- Для PG-тестов нужны `initdb`/`pg_ctl` в `PATH`; Docker не обязателен.
- Для Linux app-image нужен `jpackage` из JDK 21; на Void Linux без `jmods`
  используется `--runtime-image` на установленный JDK.

## Кодировка файлов

Русские строки в `src/main/resources/i18n/messages_*.properties` хранятся в
**UTF-8**. В IntelliJ IDEA откройте
`Settings → Editor → File Encodings` и установите для **Properties Files**
кодировку `UTF-8` (не `ISO-8859-1`) и выключите
`Transparent native-to-ASCII conversion`. В репозитории это уже задано через
`.editorconfig`; после изменения настроек переоткройте файл.

## IntelliJ IDEA

Готовые конфигурации: `.run/Archaeo SQLite.run.xml` и
`.run/Archaeo PostgreSQL.run.xml`.

## Быстрый старт (SQLite, без сервера)

`F11` переключает полноэкранный режим; диалоги не сбрасывают размер окна.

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
- Итог: **65 тестов, 0 ошибок** (`mvn clean verify`).
- JaCoCo report: `target/site/jacoco/index.html`.
- Бенчмарк: 100 000 записей, SQLite FTS avg 40.6 мс, PG search 67.3 мс
  (без `pg_trgm`), фильтр 13.9 мс.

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
`.github/workflows/build-installers.yml` собирает Linux и Windows (macOS не поддерживается).
Тихая установка: `Archaeo-1.4.0.exe /quiet` или
`msiexec /i Archaeo-1.4.0.msi /qn`.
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
assets/readme/  скриншоты интерфейса для README
installer/ build-linux.sh, build-windows.ps1
scripts/ check-db.sh, benchmark-sqlite.py, backup-sqlite.sh, backup.ps1
```


## Материалы курсового проекта

Word-отчёт, презентация и PDF-версии в репозиторий не входят. Расширенный
разбор SRS, БД, API и Q&A - в локальном файле `Курсач отчет.md`.

## Документация

Документация по этапам, SRS, архитектурным решениям, БД и API в репозиторий
не входит.

- [`assets/readme/er.png`](assets/readme/er.png) - ER-модель.
