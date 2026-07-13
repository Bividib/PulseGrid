FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace/backend
COPY backend .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -pl worker-agent -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /workspace
COPY --from=build /workspace/backend/worker-agent/target/worker-agent-*.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
