# CI/CD hxku-terminal

GitHub Actions выбран, потому что код и pull request уже находятся в GitHub,
а для публикации в GitHub Container Registry можно использовать токен самого
workflow. Конфигурация находится в [ci.yaml](../.github/workflows/ci.yaml).
История запусков доступна в [GitHub Actions](https://github.com/hxku228/hxku-terminal/actions/workflows/ci.yaml).

## Когда запускается пайплайн

- При push в `main` и для pull request в `main`.
- Вручную через **Actions → CI → Run workflow**.
- Публикация Analyzer в GHCR запускается при push в `main` после всех проверок.

## Что проверяет CI

| Задание | Что выполняется |
| --- | --- |
| Сборка и тесты | Матрица из Analyzer, Market Data, Tracking, Trading, Portfolio и Gateway. Для каждого приложения Maven Wrapper запускает `verify` на Java 17. Сюда входят модульные и API-тесты. Для Market Data дополнительно запускается Redis, чтобы проверить кэш. |
| Сборка образов | Для каждого приложения Docker упаковывает JAR из того же Maven-прогона. Образы собираются только после успешных тестов соответствующего приложения. |
| Проверка контрактов | Redocly проверяет OpenAPI, AsyncAPI CLI проверяет контракты Kafka. |
| Сквозная проверка автопокупки | `scripts/check-lab4.py` поднимает временный стенд с PostgreSQL, Kafka и Redis. Через Gateway проверяются REST-связи, успешная покупка и продажа, отказ с компенсацией и ожидание результата при таймауте. |
| Публикация Analyzer | Пайплайн скачивает образ, собранный в CI, и загружает его в `ghcr.io/hxku228/hxku-terminal/analyzer` с тегом `sha-<полный SHA коммита>`. |

Зависимости Maven кэшируются по `pom.xml`. В **Artifacts** доступны
`tests-<service>` с отчётами Surefire и `lab4-smoke` с логом сквозного прогона.
Отчёты сохраняются и при ошибке. Если одна проверка падает, остальные элементы
матрицы могут завершиться, а публикация блокируется.

Задания проверки работают с `contents: read`. Право `packages: write` выдано
только заданию публикации. Оно использует `GITHUB_TOKEN` текущего прогона.
Если у пакета GHCR отдельные настройки доступа, репозиторию `hxku-terminal`
нужно разрешить публикацию в настройках пакета. [Документация GitHub](https://docs.github.com/en/actions/tutorials/publish-packages/publish-docker-images)

## Локальная проверка

Из корня репозитория запусти обычный Maven-прогон, сборку образов и сквозной тест.

```bash
./services/analyzer/mvnw -B -ntp verify -f services/analyzer/pom.xml
docker compose build analyzer market-data tracking trading portfolio gateway
python3 scripts/check-lab4.py
```

Скрипт сквозной проверки сам выполняет Maven `verify` для всех приложений. Если
JAR-файлы уже собраны, можно добавить `--skip-build`. Для проверки контрактов
запусти те же версии инструментов, что в CI.

```bash
npx --yes @redocly/cli@2.77.0 lint api/*.openapi.yaml
(
  for contract in api/*.asyncapi.yaml; do
    npx --yes @asyncapi/cli@6.3.1 validate "$contract" || exit 1
  done
)
```

## Демонстрация

При локальной проверке прошли Maven-сборки всех шести приложений, сборка
шести Docker-образов, тест с Redis и проверка контрактов. Сквозной прогон
закончился сообщением `Lab 4 checks passed`. Временная копия Analyzer с
заведомо неверным ожидаемым значением вернула код `1`.

```text
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

Для успешного сценария открой зелёный запуск в Actions. В задании одного из
сервисов покажи отчёт Maven, затем шаг сборки Docker-образа. В сквозной проверке
покажи покупку с тейк-профитом и два случая компенсации. На пуше в `main` открой
шаг публикации и сверь тег образа с коммитом запуска.

Чтобы воспроизвести красный прогон, в отдельной временной ветке добавь в
Analyzer тест с заведомо неверным ожидаемым значением и открой черновой PR.
Покажи ошибку в **Собрать сервис и запустить тесты**, отчёт `tests-analyzer`
и пропущенный шаг сборки образа. Публикация ограничена пушем в `main`. Для
локального показа достаточно временной копии сервиса с падающим тестом и
команды `./mvnw -B -ntp verify`.
