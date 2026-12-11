# Market Data Service

REST, собственная PostgreSQL, Redis-кеш и публикация событий в Kafka.
Внешние API и Gateway пока не подключены.
Профиль demo загружает фиктивные данные из контракта, а не реальные котировки.

## Локальный запуск

В services/docker скопируйте .env.example в .env и задайте собственный пароль.

```bash
docker compose --env-file .env -f compose.market-data.yaml up -d
```

При запуске MarketDataApplication из IDEA задайте переменные окружения:

- MARKET_DATA_DB_PASSWORD: пароль из .env.
- JWT_ISSUER_URI: адрес realm Keycloak (по умолчанию http://localhost:8080/realms/hxku-terminal).
- SPRING_PROFILES_ACTIVE=demo: если нужны фиктивные записи.

Из папки сервиса с теми же переменными можно запустить ./mvnw spring-boot:run.
Flyway создаёт таблицы при старте. Данные хранятся в Docker volume.
Health: http://localhost:8082/actuator/health.

Реализованы GET /api/v1/token/{mint}, /api/v1/pools и /internal/v1/tokens/{mint}.
Все три маршрута требуют JWT. Проверяются подпись, issuer и срок действия токена.
Keycloak этим Compose не запускается: подключение авторизации и Gateway — отдельный этап.
Токен доступа передаётся заголовком Authorization: Bearer <JWT>.
Пагинация: page от 0, size от 1 до 100, сортировка по адресу пула.

## Проверка

```bash
./mvnw verify
```

Unit-тесты проверяют валидацию и пагинацию. API-тесты используют JDBC и Flyway,
H2 в PostgreSQL-режиме и мок JwtDecoder. H2 есть только в test scope.
Это не проверка реального Keycloak или PostgreSQL.

Для запуска API-тестов на отдельной PostgreSQL задайте TEST_DB_URL, TEST_DB_USER,
TEST_DB_PASSWORD. Внимание: тесты очищают tokens, token_tags и pools;
используйте только отдельную тестовую базу.

Сборка образа: ./mvnw compile jib:dockerBuild.

## Redis-кеш

Compose запускает Redis на localhost:6379. При необходимости задайте REDIS_HOST
и REDIS_PORT для приложения. Записи токенов хранятся как JSON под ключом
market-data:token:v1:<mint>. TTL — 10 секунд, настраивается market-data.cache.ttl.

Сначала сервис проверяет Redis; при промахе читает PostgreSQL и заполняет кеш.
Ошибка Redis не блокирует чтение PostgreSQL. Ошибки 404 и списки пулов не кешируются.
Обращения к Redis ограничены таймаутами 300 мс. Health Redis отключён, потому что
это необязательная зависимость; ошибки кеша логируются.

TTL отсчитывается от записи в кеш, а не от updatedAt. Сам кеш не обновляет котировки:
updatedAt по-прежнему показывает время исходных данных. При появлении обновления
токенов потребуется согласовать обновление БД и инвалидирование кеша.

Обычный ./mvnw verify проверяет попадание/промах кеша и отказ Redis через моки.
Для дополнительного теста записи и истечения TTL в настоящем Redis задайте
TEST_REDIS_PORT (Redis должен быть доступен на 127.0.0.1). Без этой переменной
RedisCacheIntegrationTest пропускается. Тест использует уникальный ключ и удаляет его.

## События Kafka

Compose запускает один локальный брокер Kafka. Запущенный из IDEA сервис
подключается к `localhost:9092`. Адрес переопределяется через
`KAFKA_BOOTSTRAP_SERVERS`. Для сервиса внутри сети Compose адрес брокера
`kafka:29092`.

На чистой демонстрационной БД профиль `demo` сохраняет токен и пул и формирует
три события по [AsyncAPI](../../api/market-data.asyncapi.yaml).

- `md.token.discovered` — обнаружен тестовый токен.
- `md.price.tick` — зафиксирована его начальная цена.
- `md.liquidity.changed` — зафиксирована начальная ликвидность тестового пула.

При повторном запуске уже существующие токен и пул не создают новые события.
Если демонстрационные строки были загружены до появления outbox, для просмотра
новых событий используй отдельную чистую демонстрационную БД.

События записываются в `event_outbox` в одной транзакции с данными. Фоновая
задача читает до 10 записей за проход и помечает каждую после подтверждения
Kafka. При сбое запись остаётся на повтор. Если процесс остановится после
подтверждения Kafka, но до обновления базы, сообщение может прийти повторно
с тем же `eventId`. Ключ Kafka — mint токена.

Пример чтения из брокера. Выполни в папке `services/docker` после запуска
приложения с профилем `demo`; чтение завершится после первого сообщения.

```bash
docker compose --env-file .env -f compose.market-data.yaml exec kafka \
  /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:29092 \
  --topic md.token.discovered --from-beginning --max-messages 1 --timeout-ms 10000 \
  --property print.key=true
```
