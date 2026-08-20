plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.spring")
}

dependencies {
    api(platform(libs.spring.boot.dependencies))

    api(project(":blcks-storage"))
    api("org.springframework.boot:spring-boot")
    api("org.springframework:spring-webmvc")
    api("org.springframework.security:spring-security-web")
    api("org.springframework.security:spring-security-config")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-xml")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")

    testImplementation("org.springframework.boot:spring-boot-starter-web")
    testImplementation("org.springframework.boot:spring-boot-starter-security")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(platform("software.amazon.awssdk:bom:2.46.7"))
    testImplementation("software.amazon.awssdk:s3")
}
