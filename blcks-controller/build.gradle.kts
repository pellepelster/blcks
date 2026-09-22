plugins {
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring")
    alias(libs.plugins.spring.boot)
    id("io.spring.dependency-management") version "1.1.7"
    id("org.springdoc.openapi-gradle-plugin") version "1.9.0"
    // the standard gradle packaging plugin: `distZip` bundles the start scripts, the
    // application jar and its runtime dependencies into one archive - the image takes it
    application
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
    implementation(libs.caffeine)
    implementation(libs.dnsjava)
    // the token bucket behind every rate limit, and the backend that holds the buckets in
    // memory; see backend/ratelimit/RateLimitBuckets for what a durable backend would take
    implementation(libs.bucket4j.core)
    implementation(libs.bucket4j.caffeine)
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
    // builds the contrib/examples/java-spring-wuphf artifacts the service tests deploy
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
            "http://localhost:8080/api-docs/core" to "openapi.json",
            "http://localhost:8080/api-docs/frontend" to "frontend-openapi.json",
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
        description = "Builds contrib/examples/java-spring-wuphf into java-spring-wuphf.zip."

        val example = rootProject.layout.projectDirectory.dir("contrib/examples/java-spring-wuphf")
        workingDir = example.asFile
        commandLine("./gradlew", "--quiet", "dist")

        inputs.dir(example.dir("src"))
        inputs.file(example.file("build.gradle.kts"))
        outputs.file(example.file("build/distributions/java-spring-wuphf.zip"))
    }

tasks.test {
    dependsOn(javaSpringExampleDist)
}

tasks.register("generate") {
    group = "build"
    description = "Generates the OpenAPI specs by booting the application with the `openapi` profile."
    dependsOn("generateOpenApiDocs")
}

application {
    mainClass = "de.solidblocks.cloud.backend.SolidblocksApplicationKt"
}

// What the controller states as its version (see `ControllerVersion`): the short commit hash, or
// `VERSION` when the build was given one - the `dev:controller:build` mise task computes both. A
// build that passes neither, an IDE build or a test, says `dev`.
//
// Gradle never asks git itself: the value arrives as a property, so no task in the `assemble` or
// `check` chain runs a command (see CLAUDE.md). Deliberately not `project.version`, which would put
// the value into every archive name - `distZip` is named `dist.zip` on purpose.
val blcksVersion =
    providers
        .gradleProperty("blcksVersion")
        .orElse(providers.environmentVariable("VERSION"))
        .orElse("dev")

// Stamped on every jar this module builds, `jar` (the one the distribution ships) and `bootJar`
// alike. `ControllerVersion` reads it back from the manifest at runtime.
tasks.withType<Jar>().configureEach {
    manifest {
        attributes(
            "Implementation-Title" to "blcks-controller",
            "Implementation-Version" to blcksVersion,
        )
    }
}

// The deliverable is always `dist.zip`, whatever the module is versioned - the same
// name the example service under contrib/examples uses. Dropping the version also
// takes it off the archive's single root directory, so the image has a stable path.
tasks.named<Zip>("distZip") {
    archiveFileName = "dist.zip"
    archiveVersion = ""
}

// Spring Boot keeps `developmentOnly` dependencies (devtools) on the runtime classpath, so
// `bootRun` has them, and drops them again from `bootJar`. The distribution takes the runtime
// classpath as it is, so it has to drop them too: devtools in a deployed image brings its
// restart class loader and the property defaults that turn caching off. Spring Boot's
// `productionRuntimeClasspath` is the same classpath without them.
val developmentOnlyFiles =
    configurations.named("runtimeClasspath").get().minus(
        configurations.named("productionRuntimeClasspath").get(),
    )

distributions {
    main {
        contents {
            exclude { it.file in developmentOnlyFiles.files }
        }
    }
}

tasks.named<CreateStartScripts>("startScripts") {
    classpath = files(tasks.named("jar")) + configurations.named("productionRuntimeClasspath").get()
}

// The image takes the zip, so the three other archives the `application` and spring boot
// plugins register would only add hundreds of megabytes to every `assemble`.
listOf("distTar", "bootDistZip", "bootDistTar").forEach { archive ->
    tasks.named(archive) { enabled = false }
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

// The image the controller runs as. The image itself is described by the Dockerfile
// beside this file - what goes in, and why, is stated there.
val controllerImage = "blcks-controller:latest"

// The requirements file of the bundled ansible collection: the versions of the
// collections its roles reach for outside `ansible.builtin`, which the image installs.
val ansibleRequirements = rootProject.layout.projectDirectory.file("blcks-ansible/requirements.yml")

// Builds the image from the Dockerfile. The distribution archive and the ansible
// requirements are copied into a build context of their own, so the context stays the
// two files the Dockerfile reads rather than the whole module directory.
//
// Image builds are named `dockerBuild` across the build (see CLAUDE.md). The image
// packages what `assemble` produced, so it always builds that first.
tasks.register<Exec>("dockerBuild") {
    group = "docker"
    description = "Builds the blcks-controller image."
    dependsOn("assemble")
    // `docker build` resolves the base image from the local daemon, so the image this
    // one is built on has to have been built before it.
    dependsOn(":blcks-base-image:dockerBuild")

    val distZip = tasks.named<Zip>("distZip")
    val contextDir = layout.buildDirectory.dir("docker")

    inputs.file(distZip.flatMap { it.archiveFile })
    inputs.file("Dockerfile")
    inputs.file(ansibleRequirements)
    outputs.dir(contextDir)

    doFirst {
        val dir = contextDir.get().asFile
        // Emptied rather than written over: everything the daemon is sent has to be
        // something this task put there, not what an earlier build left behind.
        delete(dir)
        dir.mkdirs()
        copy {
            from(distZip)
            from("Dockerfile")
            from(ansibleRequirements)
            into(dir)
        }
    }

    commandLine(
        "docker",
        "build",
        "--tag",
        controllerImage,
        contextDir.get().asFile.absolutePath,
    )
}

// `dockerBuild` is deliberately not wired into `assemble`, like the other image builds
// in this repository: shelling out to `docker build` on every IDE build makes editing
// crawl. Image builds are always explicit, and always come from mise -
// `mise dev:controller:build`.
