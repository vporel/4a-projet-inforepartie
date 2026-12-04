# ---- Build ----
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---- Runtime ----
# Pas -alpine : cette variante n'existe pas pour ARM (Mac Apple Silicon)
FROM eclipse-temurin:17-jre
RUN groupadd --system app && useradd --system --gid app app \
 && mkdir -p /data/photos && chown -R app:app /data
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
