# Build multi-etapa: no necesitas Maven ni Java instalados en tu PC, solo Docker.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
ARG SKIP_TESTS=false
RUN mvn -q -B package -DskipTests=${SKIP_TESTS}

# Kafka Streams usa RocksDB (librería nativa compilada para glibc): NO funciona en Alpine (musl).
# Por eso este servicio usa la imagen Ubuntu de Temurin.
FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends wget && rm -rf /var/lib/apt/lists/* \
    && groupadd -r app && useradd -r -g app -m app
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=90s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
