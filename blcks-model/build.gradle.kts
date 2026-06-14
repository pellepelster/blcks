import org.jooq.meta.jaxb.Property

plugins {
    `java-library`
    kotlin("jvm") version "2.1.21"
    id("org.jooq.jooq-codegen-gradle") version "3.20.3"
}

group = "io.pelle"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

// The jOOQ plugin generates into build/generated-sources/jooq by default. Add it
// as a plain source directory (rather than the task provider, which trips a
// ConcurrentModificationException in source-tree resolution when this project is
// consumed as a dependency) and wire the codegen task as an explicit input.
sourceSets {
    main {
        java.srcDir(layout.buildDirectory.dir("generated-sources/jooq"))
    }
}

tasks.named("compileKotlin") { dependsOn("jooqCodegen") }
tasks.named("compileJava") { dependsOn("jooqCodegen") }

dependencies {
    api("org.jooq:jooq:3.20.3")

    jooqCodegen("org.jooq:jooq-meta-extensions-liquibase:3.20.3")
    jooqCodegen("com.h2database:h2:2.3.232")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.testcontainers:postgresql:1.21.4")
    testImplementation("org.testcontainers:junit-jupiter:1.21.4")
    testImplementation("org.liquibase:liquibase-core:4.25.1")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
    testRuntimeOnly("org.postgresql:postgresql:42.7.10")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    if (System.getenv("DOCKER_HOST") == null) {
        environment("DOCKER_HOST", "unix:///var/run/docker.sock")
    }
    systemProperty("api.version", "1.44")
}

jooq {
    configuration {
        generator {
            database {
                name = "org.jooq.meta.extensions.liquibase.LiquibaseDatabase"
                properties.add(
                    Property().withKey("rootPath")
                        .withValue(project.projectDir.absolutePath)
                )
                properties.add(
                    Property().withKey("scripts")
                        .withValue("src/main/resources/db/changelog/db.changelog-master.yaml")
                )
                properties.add(Property().withKey("includeLiquibaseTables").withValue("false"))
            }
            target {
                packageName = "de.solidblocks.model.jooq"
            }
        }
    }
}
