# Stage 1: Build JAR
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

COPY pom.xml maven-settings.xml ./
COPY src src
RUN mvn -B -s maven-settings.xml -DskipTests package

# Stage 2: Minimal runtime image tuned for small (~512 MB) containers
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S safora && adduser -S safora -G safora

COPY --from=build --chown=safora:safora /app/target/safora-backend-*.jar /app/app.jar

USER safora

ENV SERVER_PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=65.0 -XX:InitialRAMPercentage=25.0 -XX:+UseSerialGC -XX:MaxMetaspaceSize=128m -Xss512k -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${SERVER_PORT}/api/v1/health/live" > /dev/null || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
