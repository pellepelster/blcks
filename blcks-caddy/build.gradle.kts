plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring") version "2.1.21"
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))
    api("org.springframework.boot:spring-boot")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
}
