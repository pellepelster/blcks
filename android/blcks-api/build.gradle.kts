// the bodies of the grocery lists, generated at build time from the openapi.json of blcks; never edited
// or copied by hand. The apps that still use the api of swiss-army-knife have :api
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.openapi.generator)
}

val spec = rootProject.layout.projectDirectory.file("../openapi.json")

// only what an administrator uses. The names of the pages start with PageOf: a generic PageResponse of core reads them
val excluded = setOf("GroceryDetails", "GroceryOwnerRequest")

@Suppress("UNCHECKED_CAST")
val models: List<String> =
    run {
        val document = groovy.json.JsonSlurper().parse(spec.asFile) as Map<String, Any?>
        val schemas = (document["components"] as Map<String, Any?>)["schemas"] as Map<String, Any?>
        schemas.keys.filter { it.startsWith("Grocery") && it !in excluded }.sorted()
    }

val generated = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin")
    inputSpec.set(spec.asFile.path)
    outputDir.set(generated.get().asFile.path)
    modelPackage.set("io.pelle.sak.api.blcks")
    globalProperties.set(mapOf("models" to models.joinToString(","), "modelDocs" to "false", "modelTests" to "false"))
    configOptions.set(mapOf("serializationLibrary" to "kotlinx_serialization", "sourceFolder" to "src/main/kotlin"))
    // an id counts up from 1 on each deployment, so Int is enough; the apps use it everywhere
    typeMappings.set(mapOf("long" to "kotlin.Int", "integer" to "kotlin.Int", "number" to "kotlin.Double"))
    cleanupOutput.set(true)
}

// the spec is a path to the plugin; its content is the input, so a new openapi.json generates the models again
val generate =
    tasks.named("openApiGenerate") {
        inputs.file(spec).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.dir(generated)
    }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets.main {
        kotlin.srcDir(generate.map { generated.get().dir("src/main/kotlin") })
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}
