// The connect CLI is a go program; this project exists only to generate its API client
// from the backend's OpenAPI spec, the same way blcks-frontend and blcks-admin-cli
// generate theirs. No kotlin plugin, so nothing here joins the compile or check chain -
// the go build itself is a mise task (`mise run dev:cli:build`).
plugins {
    id("org.openapi.generator")
}

val openApiSpec = project(":blcks-controller").layout.buildDirectory.file("openapi/openapi.json")

// Generated straight into the go module rather than into build/: go resolves imports by
// module path, so the client has to sit where the package it is imported as lives. It is
// gitignored the way blcks-frontend's client is, so `mise run dev:generate` comes before
// the first `mise run dev:cli:build:host` on a fresh checkout.
val generatedDir = layout.projectDirectory.dir("internal/api")

openApiGenerate {
    generatorName.set("go")
    inputSpec.set(openApiSpec.map { it.asFile.absolutePath })
    outputDir.set(generatedDir.asFile.absolutePath)
    packageName.set("api")
    configOptions.set(
        mapOf(
            // the go module is blcks-cli's own, declared by hand; a second one here would
            // make the generated client a module of its own that nothing can import
            "withGoMod" to "false",
            "structPrefix" to "true",
            "enumClassPrefix" to "true",
        ),
    )
    // Off on purpose: the generator reads .openapi-generator-ignore out of the output
    // directory, and cleaning would delete it before it is ever consulted - which is what
    // keeps the docs, test stubs and push script out of the tree.
    cleanupOutput.set(false)
}

tasks.named("openApiGenerate") {
    mustRunAfter(":blcks-controller:generateOpenApiDocs")
}

tasks.register("generate") {
    group = "build"
    description = "Generates the connect CLI's API client from the backend's OpenAPI spec."
    dependsOn(":blcks-controller:generateOpenApiDocs", "openApiGenerate")
}
