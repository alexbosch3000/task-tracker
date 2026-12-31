# Builds the jar, then runs it on a JRE alone, as an unprivileged user.
# Base images are pinned by digest; Dependabot keeps them up to date.

FROM eclipse-temurin:25-jdk-alpine@sha256:22edbb1021420ae6e248519d1af07577742314d67d4c60fcbb2e285b7e47fa78 AS build
WORKDIR /build
COPY .mvn ./.mvn
COPY mvnw pom.xml ./
COPY src/main ./src/main
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -q -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
# sha-<commit> in CI. Reported as service.version in the traces and the metrics of the OpenTelemetry agent.
ARG VERSION=dev
# Security fixes of the system published after the base image. The name of the version makes every commit run this
# layer again, in place of an old one from the cache.
RUN : "image ${VERSION}" && apk upgrade --no-cache
COPY --from=build /build/target/task-tracker.jar /app/task-tracker.jar
COPY --from=build /build/target/otel/opentelemetry-javaagent.jar /otel/opentelemetry-javaagent.jar
COPY --chmod=755 docker-entrypoint.sh /app/docker-entrypoint.sh
# OTEL_JAVAAGENT_LOGGING: the messages of the agent follow the JSON format of the application.
ENV HOME=/tmp \
    OTEL_JAVAAGENT_LOGGING=application \
    OTEL_RESOURCE_ATTRIBUTES=service.version=${VERSION}
LABEL org.opencontainers.image.title=task-tracker \
      org.opencontainers.image.source=https://github.com/alexbosch3000/task-tracker \
      org.opencontainers.image.version=${VERSION}
WORKDIR /app
# Any other user works too: the Compose file of the NAS sets its own.
USER 10001
EXPOSE 8080 8081
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q --spider http://127.0.0.1:8080/healthz || exit 1
ENTRYPOINT ["/app/docker-entrypoint.sh"]
