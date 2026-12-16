FROM node:20-alpine AS frontend-build
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend ./
RUN npm run build

FROM eclipse-temurin:21-jdk AS backend-build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN sed -i 's/\r$//' gradlew
COPY src src
COPY --from=frontend-build /frontend/dist src/main/resources/static
RUN sh ./gradlew bootJar --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=backend-build /src/build/libs/*.jar app.jar
EXPOSE 8000
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]
