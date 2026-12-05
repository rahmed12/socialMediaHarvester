# syntax=docker/dockerfile:1
# One image: the React app and the API in one Spring Boot jar. PostgreSQL runs outside it.
# Build: docker build -t social-media-harvester .
# Run and configure: README.md, "Docker image".

# Build stage: the Maven build installs Node, builds frontend/ into the jar's static resources and packages the jar.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
COPY frontend/ frontend/
COPY src/ src/
# Tests need the test database, so they run in ./mvnw clean verify, not here.
RUN --mount=type=cache,target=/root/.m2 \
    sh ./mvnw -B -DskipTests package \
    && cp target/social-media-harvester-*.jar /workspace/app.jar

# Runtime stage: a JRE, curl for the health check, and the jar. No build tools, sources or secrets.
FROM eclipse-temurin:25-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --no-create-home --shell /usr/sbin/nologin harvester
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar
USER harvester
EXPOSE 8080
# The profile, database login and first-Admin settings are passed at docker run (README.md); none has a default here.
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD curl -fsS "http://localhost:${PORT:-8080}/actuator/health" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
