# Tracking

Первый этап — управление списком публичных кошельков пользователя. API реализует
создание, список с пагинацией, чтение, частичное изменение и удаление.
Все операции используют UUID пользователя из `sub` подтверждённого JWT.

POST требует `Idempotency-Key` в формате UUID. Ключ относится к одному
пользователю и одному запросу создания. Повтор с тем же JSON получает исходный
ответ `201`. Повтор с другим телом получает `409`, как и попытка добавить адрес,
который уже отслеживается. Удаление скрывает старую запись из списка, а повторное
добавление адреса с новым ключом создаёт новую подписку с новым ID.

`POST /api/v1/tracking/calls` запрашивает у market-data тикер и цену токена
и сохраняет их в коле на момент публикации. `GET /api/v1/tracking/calls`
возвращает общую ленту. Удалить кол может его автор. Повтор POST с тем же
ключом и телом возвращает сохранённый ответ. Для вызова market-data можно
переопределить `MARKET_DATA_URL`, по умолчанию `http://localhost:8082`.

## Запуск из IDEA

1. В папке `services/docker` добавь `TRACKING_DB_PASSWORD` в `.env` по примеру
   `.env.example`. Запусти отдельную PostgreSQL для tracking:

   ```bash
   docker compose --env-file .env -f compose.tracking-db.yaml up -d --wait
   ```

2. Запусти `TrackingApplication` с тем же `TRACKING_DB_PASSWORD`. При
   необходимости задай `JWT_ISSUER_URI` для своего Keycloak. Сервис слушает 8083
   и использует PostgreSQL на 5435.
3. С действующим JWT в переменной `ACCESS_TOKEN` добавь тестовый кошелёк:

   ```bash
   key="$(uuidgen)"
   curl -f -X POST http://localhost:8083/api/v1/tracking/wallets \
     -H "Authorization: Bearer $ACCESS_TOKEN" -H "Idempotency-Key: $key" \
     -H 'Content-Type: application/json' \
     -d '{"walletAddress":"9AuDJoa2bDgcN2fisM9nBWdunvdNiyDiZo2dFCkArq2T","label":"Автор","notificationsEnabled":true}'
   ```

Для проверки повтора выполни тот же `curl` с прежним `key`.
Профиль `demo` подключает тестовый источник покупок и сценарий автопокупки
с фиксированными настройками. При привязке торгового кошелька tracking
проверяет его через trading. Для этого нужны `TRADING_SERVICE_TOKEN` и
адрес `TRADING_URL`, по умолчанию `http://localhost:8084`.
[Демонстрация](../../docs/demo-scenarios.md).

Из папки сервиса запусти `./mvnw verify`. По умолчанию API-тесты используют H2
и тестовую аутентификацию. Чтобы проверить их на отдельной PostgreSQL, передай
`TEST_DB_URL`, `TEST_DB_USER` и `TEST_DB_PASSWORD`.
