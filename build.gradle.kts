plugins {
    java
    id("org.springframework.boot") version "3.5.16"
}

group = "com.smarthiring"
version = "0.0.1-SNAPSHOT"
description = "Smart Hiring API modular backend foundation"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(enforcedPlatform("org.springframework.boot:spring-boot-dependencies:3.5.16"))
    annotationProcessor(enforcedPlatform("org.springframework.boot:spring-boot-dependencies:3.5.16"))
    testImplementation(enforcedPlatform("org.springframework.boot:spring-boot-dependencies:3.5.16"))

    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.apache.kafka:kafka-clients")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    compileOnly("org.springframework.boot:spring-boot-configuration-processor")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:kafka")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// Tests tagged "integration" start real containers and need Docker. `test` skips them,
// `integrationTest` runs them, and `check` (so `build` and CI) runs both.
tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
}

val integrationTest by tasks.registering(Test::class) {
    description = "Runs the tests tagged 'integration' against real containers (needs Docker)."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("integration")
    }
    shouldRunAfter(tasks.test)
}

tasks.check {
    dependsOn(integrationTest)
}

tasks.jar {
    enabled = false
}
