FROM maven:3.9.9-eclipse-temurin-17-alpine AS build
WORKDIR /app
COPY . .
RUN mvn -q package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/payments-service/target/service.jar app.jar
ENV PORT=8082 DB_PATH=/data/payments.db NATS_URL=nats://nats:4222
VOLUME /data
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
