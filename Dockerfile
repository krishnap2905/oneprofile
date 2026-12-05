# Build stage
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# Runtime stage: a plain JRE, no other dependencies
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/oneprofile.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar", "serve", "--port", "8080"]
