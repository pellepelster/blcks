import liquibase.Contexts
import liquibase.LabelExpression
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.DirectoryResourceAccessor
import nu.studer.gradle.jooq.JooqEdition
import nu.studer.gradle.jooq.JooqGenerate
import org.jooq.meta.jaxb.Logging
import java.util.Properties

buildscript {
    dependencies {
        classpath("org.postgresql:postgresql:42.7.5")
        classpath("org.liquibase:liquibase-core:4.31.1")
        classpath("org.yaml:snakeyaml:2.2")
    }
}

plugins {
    `java-library`
    `java-test-fixtures`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.spring")
    kotlin("plugin.serialization")
    id("nu.studer.jooq") version "10.2.1"
}

kotlin {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated-src/jooq/main"))
}

val jooqDbUrl = "jdbc:postgresql://localhost:5432/jooq"
val jooqDbUser = "postgres"
val jooqDbPassword = "postgres"

// What the generated model is derived from, and so what decides whether either task below has
// anything left to do. Declared on both, because neither can work it out for itself: liquibase
// reads it, and jOOQ reads the schema liquibase wrote.
val jooqChangelog = layout.projectDirectory.dir("src/main/resources/db/changelog")

// Written when the changelog has been applied, so the task has an output to be up to date
// against. Without one gradle reruns it on every build - "has not declared any outputs despite
// executing actions" - and every build then needs a postgres on localhost to connect to.
val jooqMigrationStamp = layout.buildDirectory.file("jooq/migrated")

val migrateJooqDatabase by
    tasks.registering {
        description = "Applies the Liquibase changelog to the `jooq` codegen database (assumed to already exist)."
        inputs.dir(jooqChangelog).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.file(jooqMigrationStamp)
        doLast {
            // Instantiate the driver directly: DriverManager's caller-classloader check
            // can't see the buildscript classpath once additional plugins are applied.
            val properties =
                Properties().apply {
                    setProperty("user", jooqDbUser)
                    setProperty("password", jooqDbPassword)
                }
            org.postgresql.Driver().connect(jooqDbUrl, properties).use { connection ->
                val database =
                    DatabaseFactory
                        .getInstance()
                        .findCorrectDatabaseImplementation(JdbcConnection(connection))
                DirectoryResourceAccessor(file("src/main/resources")).use { accessor ->
                    Liquibase("db/changelog/db.changelog-master.yaml", accessor, database)
                        .update(Contexts(), LabelExpression())
                }
            }

            jooqMigrationStamp.get().asFile.apply {
                parentFile.mkdirs()
                writeText("applied\n")
            }
        }
    }

tasks.withType<JooqGenerate>().configureEach {
    dependsOn(migrateJooqDatabase)

    // The plugin turns its own up-to-date check off unless it is told every input is declared,
    // since it cannot see what the generation reads - which is the database schema, and the
    // schema is whatever the changelog made it. Told that, the task stops rewriting all 45
    // generated files on every build: the churn is what leaves kotlin's incremental compiler
    // resolving half a source tree, and it is why a build could fail with unresolved references
    // to classes whose files were sitting right there.
    inputs.dir(jooqChangelog).withPathSensitivity(PathSensitivity.RELATIVE)
    allInputsDeclared.set(true)
}

tasks.register("generate") {
    group = "build"
    description = "Generates the jOOQ data model from the local `jooq` codegen database."
    dependsOn("generateJooq")
}

dependencies {
    api(platform(libs.spring.boot.dependencies))

    api(project(":blcks-base"))
    implementation(project(":blcks-api"))

    api("org.jooq:jooq:3.20.3")
    api("org.springframework.boot:spring-boot-starter-jooq")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    implementation("com.github.f4b6a3:uuid-creator:6.1.1")
    implementation("org.liquibase:liquibase-core")

    // jOOQ codegen reads the schema from a running Postgres `jooq` database. The
    // driver stays on the plugin's isolated `jooqGenerator` classpath.
    jooqGenerator("org.postgresql:postgresql:42.7.5")

    // The test fixtures (ModelTestbed/ModelTestbedExtension) drive Spring test contexts, so
    // they need the JUnit Jupiter extension API, SpringExtension and ApplicationContext.
    // the detached entity builders carry health and status, whose types live in the api
    testFixturesImplementation(project(":blcks-api"))
    testFixturesImplementation("org.springframework.boot:spring-boot-starter-test")
    // ModelTestConfiguration wires the local `test` database, so every consumer of the
    // fixtures needs the driver at test runtime.
    testFixturesRuntimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
}

jooq {
    version.set("3.20.3")
    edition.set(JooqEdition.OSS)

    configurations {
        create("main") {
            jooqConfiguration.apply {
                logging = Logging.WARN
                jdbc.apply {
                    driver = "org.postgresql.Driver"
                    url = jooqDbUrl
                    user = jooqDbUser
                    password = jooqDbPassword
                }
                generator.apply {
                    name = "org.jooq.codegen.KotlinGenerator"
                    generate.apply {
                        // Self-referential fk_deployments_superseded_by makes the to-many
                        // implicit join path collide with the to-one path; the paths are unused.
                        isImplicitJoinPathsToMany = false
                    }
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
