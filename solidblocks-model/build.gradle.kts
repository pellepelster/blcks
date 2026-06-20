import nu.studer.gradle.jooq.JooqEdition
import nu.studer.gradle.jooq.JooqGenerate
import org.gradle.process.JavaExecSpec
import org.jooq.meta.jaxb.Logging

plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring") version "2.1.21"
    id("nu.studer.jooq") version "10.2.1"
}

// Small, isolated source set holding only the Testcontainers/Liquibase bootstrap
// invoked by jOOQ codegen (see JooqInit). It must not depend on the generated jOOQ
// sources, so it lives apart from `main`.
sourceSets {
    create("jooqInit")
}

// The KotlinGenerator output (build/generated-src/jooq/main) is added as a plain
// Kotlin source dir; codegen runs before compilation.
kotlin {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated-src/jooq/main"))
}

tasks.named("compileKotlin") { dependsOn("generateJooq") }

// The codegen DB runs in nu.studer's forked JVM. Pin the docker-java API version
// and Docker host so Testcontainers can reach the daemon (mirrors
// de.solidblocks.testcontainers-conventions, which only covers Test tasks).
tasks.withType<JooqGenerate>().configureEach {
    javaExecSpec =
        Action<JavaExecSpec> {
            systemProperty("api.version", "1.44")
            environment("DOCKER_HOST", System.getenv("DOCKER_HOST") ?: "unix:///var/run/docker.sock")
        }
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))

    api("org.jooq:jooq:3.20.3")
    api("org.springframework.boot:spring-boot-starter-jooq")

    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    implementation("com.github.f4b6a3:uuid-creator:6.1.1")
    implementation("org.liquibase:liquibase-core")
    implementation("org.springframework.security:spring-security-crypto")

    // Bootstrap source set: only needs Liquibase + JDBC to migrate the codegen DB.
    "jooqInitImplementation"("org.liquibase:liquibase-core:4.31.1")

    // jOOQ codegen runs against an ephemeral Testcontainers Postgres. These stay on
    // the plugin's isolated `jooqGenerator` classpath, never the module's own.
    jooqGenerator(sourceSets["jooqInit"].runtimeClasspath) // bootstrap class + kotlin-stdlib + Liquibase
    jooqGenerator(files("src/main/resources")) // changelog on the classpath for the bootstrap
    jooqGenerator("org.postgresql:postgresql:42.7.5")
    jooqGenerator("org.testcontainers:postgresql:1.20.6")
    jooqGenerator("org.slf4j:slf4j-simple:1.7.36") // surface codegen/Testcontainers logs

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.testcontainers:junit-jupiter")
    testRuntimeOnly("org.postgresql:postgresql")
}

jooq {
    version.set("3.20.3")
    edition.set(JooqEdition.OSS)

    configurations {
        create("main") {
            jooqConfiguration.apply {
                logging = Logging.WARN
                jdbc.apply {
                    // Testcontainers self-starting URL; the schema is applied by the
                    // TC_INITFUNCTION before jOOQ reads the database.
                    driver = "org.testcontainers.jdbc.ContainerDatabaseDriver"
                    url = "jdbc:tc:postgresql:18:///blcks?TC_INITFUNCTION=de.solidblocks.cloud.codegen.JooqInit::initialize"
                }
                generator.apply {
                    name = "org.jooq.codegen.KotlinGenerator"
                    database.apply {
                        name = "org.jooq.meta.postgres.PostgresDatabase"
                        inputSchema = "public"
                        includes = ".*"
                        excludes = "databasechangelog|databasechangeloglock"
                    }
                    target.apply {
                        packageName = "de.solidblocks.cloud.model.db"
                    }
                }
            }
        }
    }
}
