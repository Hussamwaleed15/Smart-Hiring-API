FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# A Windows checkout may give gradlew CRLF line endings, which Linux cannot run.
RUN sed -i 's/\r$//' gradlew
COPY src src
RUN sh ./gradlew bootJar --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]
