FROM maven:3.9.9-eclipse-temurin-17 AS build
ARG SERVICE
WORKDIR /workspace
COPY services/${SERVICE}/pom.xml ./pom.xml
COPY services/${SERVICE}/src ./src
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -ntp -Dmaven.test.skip=true package && cp target/*.jar /app.jar

FROM eclipse-temurin:17-jre-jammy AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
USER 10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime AS app
COPY --from=build /app.jar ./app.jar

FROM runtime AS verified-app
COPY --from=verified /app.jar ./app.jar

FROM python:3.12-alpine AS issuer
RUN apk add --no-cache openssl
COPY scripts/lab4_auth.py /app/lab4_auth.py
CMD ["python3", "/app/lab4_auth.py"]
