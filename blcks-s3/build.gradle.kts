plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.spring") version "2.1.21"
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))

    api(project(":blcks-storage"))
    api("org.springframework.boot:spring-boot")
    api("org.springframework:spring-webmvc")
    api("org.springframework.security:spring-security-web")
    api("org.springframework.security:spring-security-config")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-xml")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.springframework.boot:spring-boot-starter-web")
    testImplementation("org.springframework.boot:spring-boot-starter-security")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(platform("software.amazon.awssdk:bom:2.46.7"))
    testImplementation("software.amazon.awssdk:s3")
}
