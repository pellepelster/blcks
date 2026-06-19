plugins {
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring") version "2.1.21"
    id("org.springframework.boot") version "3.5.6"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.springdoc.openapi-gradle-plugin") version "1.9.0"
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jooq")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
    implementation("org.keycloak:keycloak-admin-client:26.0.4")
    implementation(project(":solidblocks-model"))
    implementation("org.liquibase:liquibase-core")
    runtimeOnly("org.postgresql:postgresql")
    // Kotlin support for Jackson (data-class (de)serialization) and reflection.
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    developmentOnly("org.springframework.boot:spring-boot-devtools")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("com.github.dasniko:testcontainers-keycloak:3.6.0")
}

// Configures the springdoc plugin's `generateOpenApiDocs` task, which boots the
// app and writes the OpenAPI spec consumed by the frontend client generator.
openApi {
    outputDir.set(
        layout.buildDirectory
            .dir("openapi")
            .get()
            .asFile,
    )
    outputFileName.set("openapi.json")
    // Dump both API groups (see OpenApiGroupsConfig): the `core` group (everything
    // except the frontend-only wizard UI config endpoint) to openapi.json for JVM
    // clients, and the full `frontend` group to frontend-openapi.json for the
    // Angular client. When groupedApiMappings is set, outputFileName is ignored.
    groupedApiMappings.set(
        mapOf(
            "http://localhost:8080/v3/api-docs/core" to "openapi.json",
            "http://localhost:8080/v3/api-docs/frontend" to "frontend-openapi.json",
        ),
    )
    // The app now requires a Postgres datasource; boot it under the `openapi`
    // profile (Liquibase off, lazy init) so the spec can be dumped without a DB.
    customBootRun {
        systemProperties.put("spring.profiles.active", "openapi")
    }
}

// Forward BLCKS_ADMIN_TOKEN from the invoking environment to the forked app. The
// Gradle daemon does not pass the shell's env vars through to bootRun, so read it
// via a provider (captured per invocation) and set it on the run task explicitly.
// It defaults to a fixed local-dev token so the admin API is reachable without
// extra configuration.
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    environment("BLCKS_ADMIN_TOKEN", providers.environmentVariable("BLCKS_ADMIN_TOKEN").getOrElse("aaaa-bbbb-cccc"))
}

// The forked boot run (registered by the springdoc plugin) runs the app off the
// runtime classpath, which includes the solidblocks-model jar; declare that edge
// explicitly so Gradle doesn't flag an implicit task dependency.
tasks.matching { it.name == "forkedSpringBootRun" }.configureEach {
    dependsOn(":solidblocks-model:jar")
}
