# ---- Stage 1: build the jar with Maven + JDK ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Copy only the pom first so the dependency download is cached until the pom changes.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
# Tests are skipped here on purpose: they need Docker (Testcontainers), which is not available inside a build.
# CI runs `mvn verify` (all tests + coverage gate) as a separate step before building this image.
RUN mvn -B -q package -DskipTests

# ---- Stage 2: small runtime image with only a JRE ----
FROM eclipse-temurin:21-jre
WORKDIR /app

# Do not run as root inside the container.
RUN groupadd --system app && useradd --system --gid app --no-create-home app
COPY --from=build /build/target/incident-triage-assistant-*.jar /app/app.jar
USER app

EXPOSE 8080
# Size the heap from the container's memory limit instead of a fixed -Xmx.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
