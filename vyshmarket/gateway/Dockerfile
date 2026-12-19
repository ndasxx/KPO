FROM maven:3.9.9-eclipse-temurin-17-alpine AS build
WORKDIR /app
COPY . .
RUN mvn -q package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/gateway/target/service.jar app.jar
ENV PORT=8080 ORDERS_URL=http://orders:8081 PAYMENTS_URL=http://payments:8082
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
