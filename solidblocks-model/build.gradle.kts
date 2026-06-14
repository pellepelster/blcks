import org.jooq.meta.jaxb.Property

plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
    kotlin("plugin.spring") version "2.1.21"
    id("org.jooq.jooq-codegen-gradle") version "3.20.3"
}

// The jOOQ KotlinGenerator emits sources into build/generated-sources/jooq. Add
// it as a plain Kotlin source directory (rather than the task provider, which
// trips a ConcurrentModificationException in source-tree resolution when this
// project is consumed as a dependency) and wire codegen as a compile dependency.
kotlin {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated-sources/jooq"))
}

tasks.named("compileKotlin") { dependsOn("jooqCodegen") }

dependencies {
    // Native Gradle BOM: explicit versions below still take precedence, so jOOQ
    // stays 3.20.3 (matching the codegen plugin) over the Boot-managed version.
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))

    api("org.jooq:jooq:3.20.3")
    api("org.springframework.boot:spring-boot-starter-jooq")

    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    implementation("com.github.f4b6a3:uuid-creator:6.1.1")
    implementation("org.liquibase:liquibase-core")
    implementation("org.springframework.security:spring-security-crypto")

    jooqCodegen("org.jooq:jooq-meta-extensions-liquibase:3.20.3")
    jooqCodegen("com.h2database:h2:2.3.232")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.testcontainers:junit-jupiter")
    testRuntimeOnly("org.postgresql:postgresql")
}

jooq {
    configuration {
        generator {
            name = "org.jooq.codegen.KotlinGenerator"
            database {
                name = "org.jooq.meta.extensions.liquibase.LiquibaseDatabase"
                properties.add(
                    Property()
                        .withKey("rootPath")
                        .withValue(project.projectDir.absolutePath),
                )
                properties.add(
                    Property()
                        .withKey("scripts")
                        .withValue("src/main/resources/db/changelog/db.changelog-master.yaml"),
                )
                properties.add(Property().withKey("includeLiquibaseTables").withValue("false"))
            }
            target {
                packageName = "de.solidblocks.model.db"
            }
        }
    }
}
