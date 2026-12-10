# syntax=docker/dockerfile:1
FROM eclipse-temurin:8u514-b01-jdk-jammy@sha256:1875de38138b685e8fb03963db7a4bb1427c397c6eeb46f87e9e68ef427fa1b7 AS builder
WORKDIR /build
# The wrapper verifies the ZIP checksum. Without unzip it downloads a tarball.
RUN apt-get update && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
COPY backend/mvnw backend/pom.xml ./
COPY backend/.mvn/ .mvn/
COPY backend/business-runtime/pom.xml business-runtime/
COPY backend/gateway-service/pom.xml gateway-service/
COPY backend/user-service/pom.xml user-service/
COPY backend/data-service/pom.xml data-service/
COPY backend/ai-service/pom.xml ai-service/
COPY backend/curriculum-service/pom.xml curriculum-service/

ARG SERVICE=gateway-service
# With only POMs present, compile resolves the reactor classpath and plugins.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    case "$SERVICE" in \
      gateway-service|user-service|data-service|ai-service|curriculum-service) ;; \
      *) echo "Unsupported service: $SERVICE" >&2; exit 2 ;; \
    esac && ./mvnw -B -ntp -pl "$SERVICE" -am compile

COPY backend/business-runtime/src/main/ business-runtime/src/main/
COPY backend/${SERVICE}/src/main/ ${SERVICE}/src/main/
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -pl "$SERVICE" -am -Dmaven.test.skip=true package \
    && cp "$SERVICE/target/$SERVICE.jar" /build/service.jar

FROM eclipse-temurin:8u514-b01-jre-jammy@sha256:06a8d63a1eadcea9d40af631e1a1ae98a89610d1c077f768f80a39fd37a9db12 AS runtime
RUN groupadd --gid 10001 app \
    && useradd --uid 10001 --gid app --create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=builder --chown=0:0 --chmod=0444 /build/service.jar /app/service.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
