import com.github.gradle.node.npm.task.NpmTask

plugins {
  base
  id("de.solidblocks.spotless-conventions")
  id("de.solidblocks.node-conventions")
  id("org.openapi.generator")
}

val openApiSpec = project(":blcks-controller").layout.buildDirectory.file("openapi/frontend-openapi.json")

openApiGenerate {
  generatorName.set("typescript-angular")
  inputSpec.set(openApiSpec.map { it.asFile.absolutePath })
  outputDir.set(
    layout.projectDirectory
      .dir("src/app/api")
      .asFile.absolutePath,
  )
  configOptions.set(
    mapOf(
      "ngVersion" to "21.2.0",
      "providedInRoot" to "true",
      "fileNaming" to "kebab-case",
      "withInterfaces" to "true",
    ),
  )
  cleanupOutput.set(true)
}

// Ordered, not depended on: `mise dev:generate` runs both in one build, and gradle refuses the
// undeclared producer/consumer relationship otherwise.
tasks.named("openApiGenerate") {
  mustRunAfter(":blcks-controller:generateOpenApiDocs")
}

// The generated client lives inside spotless' `src/**` scan; order the tasks so
// Gradle doesn't flag the undeclared producer/consumer relationship.
tasks.named("spotlessKotlin") {
  mustRunAfter("openApiGenerate")
}

// Client generation is explicit, never part of the build cycle: the spec comes from
// `:blcks-controller:generateOpenApiDocs`, which boots the whole application - far too heavy to
// hang off `assemble` - and the generated client only changes when the API does. `mise
// dev:generate` is the entry point; the build compiles whatever was generated last.
tasks.register("generate") {
  group = "build"
  description = "Generates the Angular API client from the backend's OpenAPI spec."
  dependsOn(":blcks-controller:generateOpenApiDocs", "openApiGenerate")
}

tasks.register<NpmTask>("ngBuild") {
  dependsOn("npmInstall")
  args.set(listOf("run", "build"))
  inputs.dir("src")
  // Shared design system consumed via the blcks-theme npm package (file: dependency).
  inputs.dir(rootProject.layout.projectDirectory.dir("blcks-theme/scss"))
  inputs.files("package.json", "angular.json", "tsconfig.json", "tsconfig.app.json")
  outputs.dir(layout.buildDirectory.dir("dist"))
}

tasks.named("assemble") {
  dependsOn("ngBuild")
}
