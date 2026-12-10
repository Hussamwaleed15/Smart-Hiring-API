# ADR 0001: Gradle Kotlin DSL Build

- Status: Accepted
- Date: 2026-12-08
- Decision owner: Project owner

## Context

The project owner approved replacing Maven across the project. The backend baseline is Java 21 and Spring Boot 3.5.16;
application source must remain Java and the official API contract and modular architecture must not change.

## Decision

Use Gradle Kotlin DSL and the checked-in Gradle Wrapper 8.14.3. The Wrapper distribution is pinned to the official
SHA-256 `bd71102213493060956ec229d946beee57158dbd89d0e62b91bca0fa2c5f3531`. Use a Java 21 toolchain,
JUnit Platform, Spring Boot's executable `bootJar`, and Spring Boot's enforced 3.5.16 dependency platform.

Application and test source remain Java. The Kotlin DSL is used only for build configuration.

## Consequences

- Developers and CI use `gradlew`/`gradlew.bat`; a system Gradle installation is unnecessary.
- IntelliJ IDEA imports the repository root as a Gradle project using the Wrapper and a Java 21 Gradle JVM.
- `build/libs/smart-hiring-api-0.0.1-SNAPSHOT.jar` is the executable Spring Boot artifact.
- Maven Wrapper and POM files are removed after equivalent builds and all five existing tests pass.
- Future Docker builders should copy `gradlew`, `gradle/`, `settings.gradle.kts`, and `build.gradle.kts`, then run
  `./gradlew clean bootJar --no-daemon`; CI should run `./gradlew clean build --no-daemon`.

## Rollback

Before publication, discard this patch. After an approved commit, revert that single migration commit to restore the
POM and Maven Wrapper together. Do not mix the two build systems or delete source, resources, tests, SQL, or Flyway
migrations during rollback.
