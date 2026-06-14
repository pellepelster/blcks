plugins {
    kotlin("jvm") version "2.1.21"
}

group = "io.pelle"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.microsoft.playwright:playwright:1.50.0")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // The e2e suite drives a real browser against the running local stack
    // (`mise env:local:start` + `mise dev run`), so it is opt-in: it only runs
    // when E2E=1 is set (see the `@EnabledIfEnvironmentVariable` on the test and
    // the `mise e2e` task). Always re-run; the result depends on live state.
    outputs.upToDateWhen { false }
}
