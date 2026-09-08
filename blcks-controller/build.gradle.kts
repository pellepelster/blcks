plugins {
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring")
    alias(libs.plugins.spring.boot)
    id("io.spring.dependency-management") version "1.1.7"
    id("org.springdoc.openapi-gradle-plugin") version "1.9.0"
    id("com.bmuschko.docker-spring-boot-application") version "9.4.0"
}

// blcks-hetzner-cloud's wire model is compiled against the serialization runtime ktor 3.1.2
// brings (1.8.0); the Boot BOM would put 1.6.3 on the runtime classpath, where the generated
// serializers fail with AbstractMethodError the first time a hetzner response is decoded.
extra["kotlin-serialization.version"] = "1.8.0"

// The Boot BOM pins jOOQ to 3.19.26, which would downgrade the runtime below the
// 3.20.3 that blcks-model generates its classes with. Keep codegen and runtime aligned.
extra["jooq.version"] = "3.20.3"

// The aws sdk compiles against the coroutines 1.9 api (`CancellableContinuation.resume` with a
// three-argument handler). The Boot BOM pins 1.8.1, which resolves the api jar to 1.9.0 and the
// jvm implementation to 1.8.1 - and the first aws call then fails with NoSuchMethodError.
extra["kotlin-coroutines.version"] = "1.9.0"

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    // the local cache everything in this application caches with; see CacheConfiguration
    implementation("com.github.ben-manes.caffeine:caffeine")
    implementation("org.springframework.boot:spring-boot-starter-jooq")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
    implementation(project(":blcks-base"))
    implementation(project(":blcks-caddy"))
    implementation(project(":blcks-keycloak"))
    implementation(project(":blcks-model"))
    implementation(project(":blcks-api"))
    implementation(project(":blcks-core"))
    implementation(project(":blcks-pki"))
    implementation(project(":blcks-provisioner-ansible"))
    implementation(project(":blcks-provisioner-aws"))
    implementation(project(":blcks-provisioner-hetzner"))
    implementation(project(":blcks-provisioner-libvirt"))
    implementation(project(":blcks-provisioner-postgresql"))
    implementation(project(":blcks-s3"))
    implementation(project(":blcks-victorialogs"))
    implementation("org.liquibase:liquibase-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    runtimeOnly("org.postgresql:postgresql")
    // Kotlin support for Jackson (data-class (de)serialization) and reflection.
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    implementation(project(":blcks-ssh"))
    // the syft reports a machine posts are parsed before they are logged
    implementation(project(":blcks-syft"))

    implementation("net.javacrumbs.shedlock:shedlock-spring:6.0.2")
    implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc:6.0.2")
    implementation("org.springframework.boot:spring-boot-starter-quartz")

    developmentOnly("org.springframework.boot:spring-boot-devtools")
    testImplementation(testFixtures(project(":blcks-api")))
    testImplementation(testFixtures(project(":blcks-model")))
    testImplementation(testFixtures(project(":blcks-provisioner-libvirt")))
    // builds the contrib/examples/java-spring artifacts the service tests deploy
    testImplementation(project(":blcks-infra-test"))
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

// The springdoc plugin's forked run assembles the runtime classpath itself and so
// misses the tasks producing the sibling modules' jars, which Gradle rejects as an
// undeclared dependency. Declaring the configuration covers every module on it.
tasks.matching { it.name == "forkedSpringBootRun" }.configureEach {
    dependsOn(configurations.runtimeClasspath)
}

// The frontend's production build output is baked into the jar and served at
// /console; an absent build output just leaves the jar without a console.
tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("blcks-frontend/dist/blcks-frontend/browser")) {
        into("static/console")
    }
}

// JavaSpringServiceIntegrationTest uploads the archive the example project builds. That project
// is a build of its own (it has to keep working when copied out of the repository), so it is
// invoked rather than wired in as a subproject; the declared inputs and outputs keep it from
// re-running when nothing there changed.
val javaSpringExampleDist by
    tasks.registering(Exec::class) {
        group = "build"
        description = "Builds contrib/examples/java-spring into dist.zip."

        val example = rootProject.layout.projectDirectory.dir("contrib/examples/java-spring")
        workingDir = example.asFile
        commandLine("./gradlew", "--quiet", "dist")

        inputs.dir(example.dir("src"))
        inputs.file(example.file("build.gradle.kts"))
        outputs.file(example.file("build/distributions/dist.zip"))
    }

tasks.test {
    dependsOn(javaSpringExampleDist)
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
        ":blcks-model:jar",
        ":blcks-base:jar",
        ":blcks-caddy:jar",
        ":blcks-keycloak:jar",
        ":blcks-api:jar",
        ":blcks-core:jar",
        ":blcks-pki:jar",
        ":blcks-provisioner-ansible:jar",
        ":blcks-provisioner-aws:jar",
        ":blcks-provisioner-hetzner:jar",
        ":blcks-provisioner-libvirt:jar",
        ":blcks-provisioner-postgresql:jar",
        ":blcks-s3:jar",
        ":blcks-victorialogs:jar",
    )
}

docker {
    springBootApplication {
        // The project's own base image (blcks-base-image), not a vendor JRE image: it
        // carries the unprivileged account every container in a deployed environment
        // runs as, and the JRE. Built by `mise dev:base:build`, which
        // `mise dev:controller:build` runs first.
        baseImage.set("blcks-base:latest")
        ports.set(listOf(8080))
        images.set(setOf("blcks-controller:latest"))
    }
}

// The plugin generates the Dockerfile and has no option for USER, so the instruction is
// appended to what it generated. USER is metadata rather than a build step, so it applies
// to the image however late it is added, and the base image sets the same account anyway -
// this states it where the image that runs is defined.
tasks.named<com.bmuschko.gradle.docker.tasks.image.Dockerfile>("dockerCreateDockerfile") {
    instruction("USER 10000:10000")
}

// Image builds are named `dockerBuild` across the build (see CLAUDE.md), so the entry
// point does not depend on which plugin happens to provide the underlying task - the
// bmuschko plugin registers its own `dockerBuildImage`. It packages what `assemble`
// produced, so it always builds that first.
tasks.register("dockerBuild") {
    group = "docker"
    description = "Builds the blcks-controller image."
    dependsOn("assemble", "dockerBuildImage")
}

tasks.getByName("dockerBuildImage").dependsOn("assemble")

// `docker build` resolves the base image from the local daemon, so the image this
// one is built on has to have been built before it.
tasks.getByName("dockerBuildImage").dependsOn(":blcks-base-image:dockerBuild")
