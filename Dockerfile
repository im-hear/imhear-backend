FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && sh .mvn/bootstrap-maven.sh
COPY src src
COPY tools/GenerateMemberJwtKeys.java tools/GenerateMemberJwtKeys.java
RUN ./mvnw -B -ntp verify
FROM eclipse-temurin:21-jre AS runtime-base
WORKDIR /app
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]

# CI consumes the exact JAR produced by the successful quality job.
FROM runtime-base AS ci-runtime
COPY target/imhear-backend-0.0.1-SNAPSHOT.jar app.jar

# Standalone builds retain compilation and verification.
FROM runtime-base AS production
COPY --from=build /app/target/imhear-backend-0.0.1-SNAPSHOT.jar app.jar
