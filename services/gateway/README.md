# API Gateway

Шлюз слушает `http://localhost:8086`, проверяет Bearer JWT и передаёт
запрос целевому сервису. Бэкенды также проверяют полученный JWT.

| Клиентский маршрут | Сервис |
| --- | --- |
| `/api/v1/tracking/wallets` и операции с кошельком по ID | Tracking |
| `GET /api/v1/tracking/calls`, `POST /api/v1/tracking/calls`, `DELETE /api/v1/tracking/calls/{id}` | Tracking |
| `GET /api/v1/positions` | Portfolio |
| `GET /api/v1/token/{mint}`, `GET /api/v1/pools` | Market-data |
| `GET /api/v1/analysis/{mint}` | Analyzer |
| `POST /api/v1/demo/swaps`, `POST /api/v1/demo/prices`, `GET /api/v1/demo/sagas/{intentId}` | Tracking |
| `GET /api/v1/demo/orders/{intentId}` | Trading |
| `POST /api/v1/demo/trading-wallets` | Trading |
| `PUT /api/v1/demo/wallets/{id}/copy-wallet` | Tracking |

Демо-маршруты доступны только с профилем `demo`. Они отображаются на
заданные внутренние маршруты. Произвольный путь `/internal/...` через шлюз
недоступен.

Запусти `GatewayApplication` из IDEA или `./mvnw spring-boot:run` из папки
сервиса. Задай тот же `JWT_ISSUER_URI`, что у бэкендов. Адреса бэкендов
по умолчанию локальные. Их можно переопределить через `TRACKING_URL`,
`TRADING_URL`, `PORTFOLIO_URL`, `MARKET_DATA_URL` и `ANALYZER_URL`.

`./mvnw verify` проверяет маршрутизацию, передачу токена и ключа идемпотентности,
параметры запроса и недоступность внутренних путей.
[Как запустить сценарии через Gateway](../../docs/demo-scenarios.md).
