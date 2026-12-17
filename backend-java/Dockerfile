FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY . .
RUN chmod +x mvnw && ./mvnw -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/hrmis-0.0.1-SNAPSHOT.jar /app/hrmis.jar
EXPOSE 8000
ENTRYPOINT ["java", "-jar", "/app/hrmis.jar"]
