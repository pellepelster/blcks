plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring")
}

dependencies {
    api(platform(libs.spring.boot.dependencies))
    api("org.springframework.boot:spring-boot")
    api(project(":blcks-base"))
    api(project(":blcks-core"))
    api("org.keycloak:keycloak-admin-client:26.0.4")

    testImplementation("com.github.dasniko:testcontainers-keycloak:3.6.0")
}
