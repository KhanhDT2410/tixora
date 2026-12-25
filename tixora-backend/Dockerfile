FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /app
COPY --chmod=755 mvnw ./
COPY .mvn .mvn
COPY pom.xml ./
COPY src src
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
ENV TZ=UTC
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/target/tixora-backend-*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
