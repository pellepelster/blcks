plugins {
    application
    id("de.solidblocks.kotlin-conventions")
    id("org.openapi.generator")
}

val openApiSpec = project(":blcks-controller").layout.buildDirectory.file("openapi/openapi.json")
val generatedDir = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin")
    inputSpec.set(openApiSpec.map { it.asFile.absolutePath })
    outputDir.set(generatedDir.map { it.asFile.absolutePath })
    apiPackage.set("de.solidblocks.cloud.admin.cli.api")
    modelPackage.set("de.solidblocks.cloud.admin.cli.api.model")
    packageName.set("de.solidblocks.cloud.admin.cli.api")
    configOptions.set(
        mapOf(
            "library" to "jvm-okhttp4",
            "serializationLibrary" to "jackson",
            "useCoroutines" to "false",
            "dateLibrary" to "java8",
            "enumPropertyNaming" to "UPPERCASE",
        ),
    )
    cleanupOutput.set(true)
}

sourceSets.named("main") {
    kotlin.srcDir(generatedDir.map { it.dir("src/main/kotlin") })
}

// The generated client is part of the CLI's own main source set, so it has to exist
// before compiling. The spec it reads comes from `:blcks-controller:generateOpenApiDocs`,
// which boots the application and therefore stays out of the compile path - it is run
// explicitly by `generate` below and by `mise dev:generate`.
tasks.named("compileKotlin") {
    dependsOn("openApiGenerate")
}

tasks.named("openApiGenerate") {
    mustRunAfter(":blcks-controller:generateOpenApiDocs")
}

tasks.register("generate") {
    group = "build"
    description = "Generates the admin CLI's API client from the backend's OpenAPI spec."
    dependsOn(":blcks-controller:generateOpenApiDocs", "openApiGenerate")
}

dependencies {
    implementation("com.github.ajalt.clikt:clikt:4.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.2")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")

    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

application {
    mainClass.set("de.solidblocks.cloud.admin.cli.MainKt")
}
