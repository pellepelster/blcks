plugins {
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring") version "2.1.21"
    id("org.springframework.boot") version "3.5.6"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.springdoc.openapi-gradle-plugin") version "1.9.0"
    id("com.bmuschko.docker-spring-boot-application") version "9.4.0"
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-jooq")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
    implementation(project(":solidblocks-base"))
    implementation(project(":solidblocks-caddy"))
    implementation(project(":solidblocks-keycloak"))
    implementation(project(":solidblocks-model"))
    implementation(project(":solidblocks-cloud-api"))
    implementation(project(":solidblocks-core"))
    implementation(project(":solidblocks-pki"))
    implementation(project(":solidblocks-provider-ansible"))
    implementation(project(":solidblocks-provider-libvirt"))
    implementation(project(":solidblocks-s3"))
    implementation(project(":solidblocks-victorialogs"))
    implementation("org.liquibase:liquibase-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    runtimeOnly("org.postgresql:postgresql")
    // Kotlin support for Jackson (data-class (de)serialization) and reflection.
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    implementation("de.solidblocks:ssh:0.0.0")

    implementation("de.solidblocks:api:0.0.0")
    implementation("de.solidblocks:provisioner:0.0.0")
    implementation("net.javacrumbs.shedlock:shedlock-spring:6.0.2")
    implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc:6.0.2")
    implementation("org.springframework.boot:spring-boot-starter-quartz")

    developmentOnly("org.springframework.boot:spring-boot-devtools")
    testImplementation(testFixtures(project(":solidblocks-cloud-api")))
    testImplementation(testFixtures(project(":solidblocks-model")))
    testImplementation(testFixtures(project(":solidblocks-provider-libvirt")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.awaitility:awaitility-kotlin:4.2.2")
    testImplementation(platform("software.amazon.awssdk:bom:2.46.7"))
    testImplementation("software.amazon.awssdk:s3")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
}

openApi {
    outputDir.set(
        layout.buildDirectory
            .dir("openapi")
            .get()
            .asFile,
    )
    outputFileName.set("openapi.json")

    groupedApiMappings.set(
        mapOf(
            "http://localhost:8080/v3/api-docs/core" to "openapi.json",
            "http://localhost:8080/v3/api-docs/frontend" to "frontend-openapi.json",
        ),
    )

    customBootRun {
        systemProperties.put("spring.profiles.active", "openapi")
    }
}

// The frontend's production build output is baked into the jar and served at
// /console; an absent build output just leaves the jar without a console.
tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("solidblocks-frontend/dist/blcks-frontend/browser")) {
        into("static/console")
    }
}

tasks.register("generate") {
    group = "build"
    description = "Generates the OpenAPI specs by booting the application with the `openapi` profile."
    dependsOn("generateOpenApiDocs")
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    systemProperty("spring.profiles.active", "local")
}

tasks.named("forkedSpringBootRun") {
    dependsOn(
        ":solidblocks-model:jar",
        ":solidblocks-base:jar",
        ":solidblocks-caddy:jar",
        ":solidblocks-keycloak:jar",
        ":solidblocks-cloud-api:jar",
        ":solidblocks-core:jar",
        ":solidblocks-pki:jar",
        ":solidblocks-provider-ansible:jar",
        ":solidblocks-provider-libvirt:jar",
        ":solidblocks-s3:jar",
        ":solidblocks-victorialogs:jar",
    )
}

docker {
    springBootApplication {
        baseImage.set("eclipse-temurin:21-jre")
        ports.set(listOf(8080))
        images.set(setOf("blcks-controller:latest"))
    }
}

// Image builds are named `dockerBuild` across the build (see CLAUDE.md), so the entry
// point does not depend on which plugin happens to provide the underlying task — the
// bmuschko plugin registers its own `dockerBuildImage`. It packages what `assemble`
// produced, so it always builds that first.
tasks.register("dockerBuild") {
    group = "docker"
    description = "Builds the blcks-controller image."
    dependsOn("assemble", "dockerBuildImage")
}

tasks.getByName("dockerBuildImage").dependsOn("assemble")
