FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY src/main ./src/main
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine
RUN apk add --no-cache curl && addgroup -S commerce && adduser -S -G commerce commerce
WORKDIR /app
COPY --from=build /src/target/commerce-service-1.0.0.jar /app/commerce.jar
USER commerce
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=45s --retries=5 CMD curl -fsS --max-time 2 http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java","-jar","/app/commerce.jar"]
