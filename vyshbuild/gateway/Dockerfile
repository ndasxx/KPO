FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml ./
COPY common ./common
COPY file-store ./file-store
COPY file-analysis ./file-analysis
COPY gateway ./gateway
RUN mvn -q -pl gateway -am package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/gateway/target/service.jar app.jar
ENV PORT=8080 STORE_URL=http://store:8081 ANALYSIS_URL=http://analysis:8082
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
