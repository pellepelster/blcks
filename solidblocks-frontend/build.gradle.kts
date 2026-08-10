import com.github.gradle.node.npm.task.NpmTask

plugins {
  base
  id("de.solidblocks.spotless-conventions")
  id("com.github.node-gradle.node") version "7.1.0"
  id("org.openapi.generator") version "7.11.0"
}

node {
  download.set(true)
  version.set("22.22.3")
}

// The frontend needs the full API surface, including the wizard UI configuration
// endpoint and its polymorphic ConfigurationOption schemas (see OpenApiGroupsConfig).
val openApiSpec = project(":solidblocks-controller").layout.buildDirectory.file("openapi/frontend-openapi.json")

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

tasks.named("openApiGenerate") {
  dependsOn(":solidblocks-controller:generateOpenApiDocs")
}

// The generated client lives inside spotless' `src/**` scan; order the tasks so
// Gradle doesn't flag the undeclared producer/consumer relationship.
tasks.named("spotlessKotlin") {
  mustRunAfter("openApiGenerate")
}

tasks.register("generate") {
  group = "build"
  description = "Generates the Angular API client from the backend's OpenAPI spec."
  dependsOn("openApiGenerate")
}

tasks.register<NpmTask>("ngBuild") {
  dependsOn("npmInstall", "openApiGenerate")
  args.set(listOf("run", "build"))
  inputs.dir("src")
  // Shared design system consumed via the blcks-theme npm package (file: dependency).
  inputs.dir(rootProject.layout.projectDirectory.dir("solidblocks-theme/scss"))
  inputs.files("package.json", "angular.json", "tsconfig.json", "tsconfig.app.json")
  outputs.dir(layout.buildDirectory.dir("dist"))
}

tasks.named("assemble") {
  dependsOn("ngBuild")
}
