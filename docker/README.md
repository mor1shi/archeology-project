# PostgreSQL в Docker

```bash
docker compose up -d
```

По умолчанию:

- база: `archeology_db`
- пользователь: `postgres`
- пароль: `2`
- порт: `5432`
- схема приложения: `archaeo`

Параметры можно переопределить через `.env`:

```env
POSTGRES_DB=archeology_db
POSTGRES_USER=postgres
POSTGRES_PASSWORD=2
POSTGRES_PORT=5432
```

В приложении: **Настройки → Сервер PostgreSQL** — те же хост, порт, база,
пользователь, пароль и схема `archaeo`. После сохранения нажмите
**«Проверить связь»**. Миграции применяются автоматически.

Данные хранятся в volume `archaeo-pgdata`. Удалить контейнер вместе с данными:

```bash
docker compose down -v
```
