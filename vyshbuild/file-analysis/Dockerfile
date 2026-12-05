FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml ./
COPY common ./common
COPY file-store ./file-store
COPY file-analysis ./file-analysis
COPY gateway ./gateway
RUN mvn -q -pl file-analysis -am package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/file-analysis/target/service.jar app.jar
ENV PORT=8082
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
