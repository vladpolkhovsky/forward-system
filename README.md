# Forward System

## Локальный запуск

Нужен только запущенный Docker с Compose v2 и поддержкой BuildKit. Java, Gradle,
Node.js, PostgreSQL и Kafka устанавливать на хост не нужно. Из корня репозитория:

```shell
docker compose -f docker/compose.local.yaml up --build -d --wait
```

Откройте [http://localhost:8080](http://localhost:8080). Локальный логин и пароль:
`admin` / `admin`. При первом запуске Docker скачает образы, соберёт фронтенд и
бэкенд, а PostgreSQL создаст схему и тестовую учётную запись.

- Если порт занят, задайте `FORWARD_PORT`, например в Bash:
  `FORWARD_PORT=8088 docker compose -f docker/compose.local.yaml up -d --wait`.
- Обновить приложение после изменения кода: повторить запуск с `--build`.
- Посмотреть логи: `docker compose -f docker/compose.local.yaml logs -f app`.
- Остановить: `docker compose -f docker/compose.local.yaml down`.
  База, Kafka и файлы остаются в локальных Docker volumes.

Наружу опубликовано только веб-приложение на `127.0.0.1`. Вложения используют
локальный S3Mock, проверка ИИ возвращает тестовый результат, уведомления не
отправляются, а Telegram-бот отключён. Боевые ключи и `docker/.env` не нужны.
Локальный Compose использует отдельные контейнеры, сеть и данные и не заменяет
`docker/docker-compose.yml` для развёртывания.
