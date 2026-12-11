# Демонстрация автопокупки

В демонстрации участвуют tracking, trading и portfolio. У каждого сервиса
своя PostgreSQL. Команды и результаты передаются через Kafka по адресам и
схемам из AsyncAPI. Успешные записи в БД и исходящие сообщения сохраняются
вместе через outbox. Клиент обращается к этим сервисам через Gateway.

Тестовый вызов в tracking имитирует покупку источника от Helius. Профиль
`demo` задаёт сумму покупки 0.1 SOL, бюджет 0.1 SOL, стоп-лосс 10% и
тейк-профит 25%. Trading регистрирует тестовый кошелёк с фиктивным балансом
1 SOL. Мок имитирует подпись, комиссию и ответ Solana RPC. Скрипт передаёт
тестовую цену через Gateway, а tracking публикует `md.price.tick` в Kafka.
События для notification публикуются в Kafka. Отправка в Telegram остаётся
отдельной задачей.

| Сценарий | Что проверяется |
| --- | --- |
| Покупка и продажа по TP | Tracking резервирует 0.1 SOL. После `trade.executed` резерв становится расходом, а portfolio открывает позицию. Устаревшая цена не запускает продажу. Свежая цена проходит порог TP, позиция переходит из `OPEN` через `EXIT_PENDING` в `CLOSED`. Повторный тик не создаёт ещё одну продажу. |
| Окончательный отказ BUY | Trading публикует `trade.failed`. Tracking освобождает резерв, portfolio сохраняет фактическую сетевую комиссию 105 000 lamports. Позиция не создаётся. |
| Неизвестный результат RPC | Trading сохраняет ордер `PENDING` и подпись, затем повторяет проверки. Tracking держит резерв, другая покупка в его пределах не запускается. После подтверждённого отказа резерв освобождается, и следующая покупка может его занять. |

Повтор одного входного свапа дедуплицируется по отслеживаемому кошельку,
подписи и индексу инструкции. Trading учитывает каждое намерение один раз
по `intentId`, portfolio применяет результат один раз по `orderId`. Tracking
освобождает резерв только после перехода намерения из `PENDING` в итоговое
состояние. Потеря связи с брокером оставляет сообщение в outbox до подтверждения
доставки.

## Запуск

1. В `services/docker/.env` задай пароли PostgreSQL по `.env.example`. В папке
   `services/docker` подними Kafka и базы.

   ```bash
   docker compose --env-file .env -f compose.market-data.yaml \
     -f compose.tracking-db.yaml -f compose.trading-db.yaml \
     -f compose.portfolio-db.yaml up -d --wait kafka tracking-db trading-db portfolio-db
   ```

2. Запусти приложения из IDEA с `SPRING_PROFILES_ACTIVE=demo` и
   `JWT_ISSUER_URI` одного тестового realm Keycloak. Для сервисов с PostgreSQL
   задай пароль своей базы. Для бэкендов можно задать
   `SERVER_ADDRESS=127.0.0.1`, чтобы они принимали запросы только на этой машине.
   У токена тестового пользователя должен быть UUID в `sub`.

   | Сервис | Порт | Переменная пароля |
   | --- | --- | --- |
   | Tracking | 8083 | `TRACKING_DB_PASSWORD` |
   | Trading | 8084 | `TRADING_DB_PASSWORD` |
   | Portfolio | 8085 | `PORTFOLIO_DB_PASSWORD` |
   | Gateway | 8086 | — |

3. Для tracking задай `TRADING_SERVICE_TOKEN` со свежим токеном отдельного
   клиента из того же realm. Создай для него конфиденциальный клиент Keycloak
   с сервисным аккаунтом. Настрой выдачу токена через `client_credentials`,
   добавь audience `trading-service` и scope `trading:wallet:read`. Если токен
   истечёт, получи новый и перезапусти tracking с обновлённой переменной.

4. Укажи токен тестового пользователя в `ACCESS_TOKEN` и запусти скрипт
   из корня репозитория.

   ```bash
   python3 scripts/demo-copy-saga.py
   ```

Скрипт работает с одним адресом, `http://localhost:8086`. Если порт или хост
отличаются, задай `GATEWAY_URL`. Для каждого сценария скрипт добавляет
отслеживаемый кошелёк и привязывает к нему отдельный торговый кошелёк.
Tracking сначала проверяет через REST, что торговый кошелёк принадлежит
пользователю и готов к исполнению. Скрипт проверяет ордера и позиции через
Gateway, затем удаляет подписки. История сделок и позиций сохраняется.
Trading использует фиктивную цену входа 0.15 USD.

Маршруты `/api/v1/demo/*` включаются только в профиле `demo`.
Внутренние URL бэкендов шлюз напрямую не маршрутизирует. Публичное API
настроек копирования и реальное исполнение Solana остаются отдельными этапами.

## Синхронные вызовы лабораторной №4

| Кто вызывает | Внутренний REST-эндпоинт | Когда |
| --- | --- | --- |
| Analyzer → market-data | `GET /internal/v1/tokens/{mint}` | При выдаче анализа через `GET /api/v1/analysis/{mint}` |
| Tracking → market-data | `GET /internal/v1/tokens/{mint}` | При публикации кола через `POST /api/v1/tracking/calls` |
| Tracking → trading | `GET /internal/v1/wallets/{id}/execution-info?userId=...` | При привязке торгового кошелька в скрипте автопокупки |

Для проверки первых двух вызовов подними дополнительно market-data и analyzer.
Из `services/docker` запусти их базы и Redis.

```bash
docker compose --env-file .env -f compose.market-data.yaml \
  -f compose.analyzer-db.yaml up -d --wait market-data-db market-data-cache analyzer-db
```

Запусти market-data на 8082 и analyzer на 8081 с конфигурацией из их README.
Для market-data включи `demo`, чтобы он опубликовал данные тестового токена.
Для analyzer задай `ANALYZER_DB_PASSWORD`. После запуска обоих сервисов
проверь публикацию кола и получение анализа через Gateway.

```bash
mint=BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ

curl -f "http://localhost:8086/api/v1/analysis/$mint" \
  -H "Authorization: Bearer $ACCESS_TOKEN"

curl -f -X POST http://localhost:8086/api/v1/tracking/calls \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H 'Content-Type: application/json' \
  -d "{\"mint\":\"$mint\",\"text\":\"Тестовый кол\"}"
```

На чистой базе analyzer может вернуть `404`, пока не обработает первое
событие тестового токена. В ответе на публикацию кола будут тикер `MEME`
и цена на момент публикации.
