plugins {
    application
    id("de.solidblocks.kotlin-conventions")
    id("org.openapi.generator") version "7.14.0"
}

val openApiSpec = project(":solidblocks-backend").layout.buildDirectory.file("openapi/openapi.json")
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

tasks.named("openApiGenerate") {
    dependsOn(":solidblocks-backend:generateOpenApiDocs")
}

tasks.named("compileKotlin") {
    dependsOn("openApiGenerate")
}

dependencies {
    implementation("com.github.ajalt.clikt:clikt:4.4.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.2")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")
}

application {
    mainClass.set("de.solidblocks.cloud.admin.cli.MainKt")
}
