FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S schemasentry && adduser -S schemasentry -G schemasentry
WORKDIR /app
COPY --from=build /app/target/backend-*.jar app.jar
USER schemasentry
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
