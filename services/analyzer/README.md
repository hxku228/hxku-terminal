# Analyzer

Analyzer читает `md.token.discovered` и `md.liquidity.changed` из Kafka в группе
`analyzer-service`. Результат анализа и отметка об обработке `eventId` сохраняются
одной транзакцией в отдельной PostgreSQL. Повторный `eventId` не меняет результат,
а ликвидность пула обновляется только по более новому `observedAt`.

`GET /api/v1/analysis/{mint}` возвращает сохранённый анализ вместе с данными,
полученными по `GET /internal/v1/tokens/{mint}` у market-data. Analyzer передаёт
этому эндпоинту JWT из входящего запроса. Оба приложения должны доверять одному
issuer. Если анализ ещё не готов, API возвращает `404`. При недоступности
market-data ответ содержит `503` и `application/problem+json`.

Профиль `demo` использует фиктивные данные о держателях, полномочии заморозки и LP
для демонстрационного токена из market-data. Низкая ликвидность пула (менее 10 000 USD)
добавляет 20 баллов к учебной оценке риска. Без фиктивных или реальных источников
поля анализа, для которых нет данных, возвращаются как `null`.

При переходе через порог высокого риска analyzer ставит в outbox событие
`analysis.rug.detected` с оценкой, списком сработавших признаков, ключом `mint` и
`correlationId` входящего события. Порог задаётся через
`ANALYZER_RUG_ALERT_THRESHOLD` и по умолчанию равен 80. Повторный алерт возможен,
если оценка сначала упала ниже порога, а затем снова его достигла. Отсутствие
оценки само по себе не сбрасывает высокий риск.

## Локальный запуск из IDEA

1. В папке `services/docker` добавь в свой `.env` значения
   `MARKET_DATA_DB_PASSWORD` и `ANALYZER_DB_PASSWORD` по примеру `.env.example`.
2. Запусти инфраструктуру из той же папки.

   ```bash
   docker compose --env-file .env -f compose.market-data.yaml -f compose.analyzer-db.yaml up -d --wait
   ```

3. Запусти market-data с профилем `demo` по его [инструкции](../market-data/README.md).
   Первые события формируются при добавлении тестовых строк в чистую БД market-data.
4. Запусти `AnalyzerApplication` с `SPRING_PROFILES_ACTIVE=demo` и
   `ANALYZER_DB_PASSWORD` из `.env`. По умолчанию analyzer обращается к
   PostgreSQL на порту 5434, Kafka на 9092 и market-data на 8082.
   Адреса можно изменить через `ANALYZER_DB_URL`, `KAFKA_BOOTSTRAP_SERVERS` и
   `MARKET_DATA_URL`.
5. Для HTTP-проверки укажи обоим приложениям `JWT_ISSUER_URI` и сохрани
   действующий токен этого issuer в переменную `ACCESS_TOKEN`.

   ```bash
   curl -f -H "Authorization: Bearer $ACCESS_TOKEN" \
     http://localhost:8081/api/v1/analysis/BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ
   ```

Вариант с `docker-compose.yaml` запускает локальный образ analyzer и его БД
для проверки `/actuator/health`. Для демонстрации Kafka и REST используй
описанный выше запуск двух приложений.

## Проверка алерта в Kafka

Для локальной демонстрации задай analyzer `ANALYZER_RUG_ALERT_THRESHOLD=20`.
После обработки исходных событий market-data с ликвидностью 30 000 USD отправь
новое наблюдение. Из папки `services/docker` выполни:

```bash
python3 - <<'PY' | docker compose --env-file .env -f compose.market-data.yaml exec -T kafka \
  /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:29092 \
  --topic md.liquidity.changed --property parse.key=true
import json
from datetime import datetime, timezone
from uuid import uuid4

mint = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ"
now = datetime.now(timezone.utc).isoformat()
event = {
    "eventId": str(uuid4()),
    "eventType": "md.liquidity.changed",
    "schemaVersion": 1,
    "occurredAt": now,
    "correlationId": str(uuid4()),
    "payload": {
        "mint": mint,
        "poolAddress": "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa",
        "liquidityUsd": 4000,
        "observedAt": now,
    },
}
print(mint + "\t" + json.dumps(event))
PY
```

На чистом брокере прочитай первый алерт:

```bash
docker compose --env-file .env -f compose.market-data.yaml exec kafka \
  /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:29092 \
  --topic analysis.rug.detected --from-beginning --max-messages 1 --timeout-ms 10000
```

Ожидаются `riskScore: 20`, признак `LOW_LIQUIDITY` и `correlationId` из
события о ликвидности. Analyzer подтверждает отправку в своей БД после ответа Kafka.
Если процесс остановится между подтверждением Kafka и записью в БД, сообщение
может прийти повторно с тем же `eventId`.

## Тесты

Из папки analyzer выполни `./mvnw verify`. Тесты проверяют формулу риска,
повторные и устаревшие события, карточку и ответы `400/401/404/503`.
Также проверяются переход через порог высокого риска и повтор отправки алерта
после сбоя брокера. В Maven-тестах используется H2, а проверка JWT, вызов
market-data и отказ брокера воспроизводятся через моки.
