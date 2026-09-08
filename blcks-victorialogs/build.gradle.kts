plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.spring")
}

dependencies {
    api(platform(libs.spring.boot.dependencies))
    api("org.springframework.boot:spring-boot")
    api(project(":blcks-base"))
    // the release spring security's jose support brings in, so the controller has one
    implementation("com.nimbusds:nimbus-jose-jwt:9.37.4")
    // derives the public half of the signing key from the private scalar
    implementation("org.bouncycastle:bcprov-jdk18on:1.81")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
}
