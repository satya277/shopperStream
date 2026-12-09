FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src/main ./src/main
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine
RUN apk add --no-cache curl && addgroup -S discovery && adduser -S -G discovery discovery
WORKDIR /app
COPY --from=build /build/target/discovery-service-1.0.0.jar /app/discovery.jar
USER discovery
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=45s --retries=5 CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java","-jar","/app/discovery.jar"]
