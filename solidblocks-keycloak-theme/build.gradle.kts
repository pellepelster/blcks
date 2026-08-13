import com.github.gradle.node.npm.task.NpmTask

plugins {
    base
    id("de.solidblocks.spotless-conventions")
    id("com.github.node-gradle.node") version "7.1.0"
}

node {
    download.set(true)
    version.set("22.22.3")
}

// Keycloak base image bundled into the theme image; keep in sync with the rest
// of the local environment (environments/local/docker-compose.core.yml).
val keycloakVersion = "26.4"
val themeImage = "blcks-keycloak:latest"

// Keycloak 26.x loads the "all-other-versions" jar; the "22-to-25" jar targets
// older releases.
val themeJar = layout.projectDirectory.file("build_keycloak/keycloak-theme-for-kc-all-other-versions.jar")

// The Solidblocks-branded HTML email theme, packaged as a Keycloak provider JAR
// (like the login theme) from plain FreeMarker sources under `email-theme/`.
val emailThemeJar = layout.buildDirectory.file("email-theme/blcks-email-theme.jar")

// Builds the Angular sources (`ng build`) and packages them into Keycloak theme
// JAR(s) with Keycloakify, which land in `build_keycloak/`.
//
// Keycloakify shells out to `mvn` purely to zip the generated resources into a
// jar. Rather than depend on a Maven install, we put a tiny shim on the PATH
// that does the packaging with the JDK `jar` tool (see gradle/mvn-shim/mvn), so
// the build needs only Gradle + JDK + Node.
tasks.register<NpmTask>("buildKeycloakTheme") {
    dependsOn("npmInstall")
    args.set(listOf("run", "build-keycloak-theme"))

    val mvnShimDir = layout.projectDirectory.dir("gradle/mvn-shim").asFile
    environment.put("PATH", "${mvnShimDir.absolutePath}${File.pathSeparator}${System.getenv("PATH")}")
    // The shim invokes `$JAVA_HOME/bin/jar`; point it at the JDK running Gradle.
    environment.put("JAVA_HOME", System.getProperty("java.home"))

    inputs.dir("src")
    // Shared design system consumed via the blcks-theme npm package (file: dependency).
    inputs.dir(rootProject.layout.projectDirectory.dir("solidblocks-theme/scss"))
    inputs.files("package.json", "package-lock.json", "angular.json", "tsconfig.json", "tsconfig.app.json")
    inputs.file("gradle/mvn-shim/mvn")
    outputs.dir(layout.projectDirectory.dir("build_keycloak"))
}

// Packages `email-theme/` (keycloak-themes.json + FreeMarker email templates) into
// a provider JAR with the JDK `jar` tool via Gradle's Jar task — no Maven needed.
tasks.register<Jar>("buildEmailTheme") {
    from(layout.projectDirectory.dir("email-theme"))
    destinationDirectory.set(layout.buildDirectory.dir("email-theme"))
    archiveFileName.set("blcks-email-theme.jar")
}

// Builds a Keycloak container image with the themes baked in, based on the public
// Keycloak image. The theme jars are copied into the Docker build context next to
// the Dockerfile so the build context stays small.
tasks.register<Exec>("dockerBuild") {
    group = "docker"
    description = "Builds the blcks-keycloak image with the themes baked in."
    // an image packages what assemble produced, so it always builds that first
    dependsOn("assemble", "buildKeycloakTheme", "buildEmailTheme")

    val contextDir = layout.buildDirectory.dir("docker")
    inputs.file(themeJar)
    inputs.file(emailThemeJar)
    inputs.file("Dockerfile")
    outputs.dir(contextDir)

    doFirst {
        val dir = contextDir.get().asFile
        dir.mkdirs()
        copy {
            from(themeJar)
            from(emailThemeJar)
            from("Dockerfile")
            into(dir)
        }
    }

    commandLine(
        "docker",
        "build",
        "--build-arg",
        "KEYCLOAK_VERSION=$keycloakVersion",
        "-t",
        themeImage,
        contextDir.get().asFile.absolutePath,
    )
}

// `dockerBuild` is deliberately not wired into `assemble`: the IDE runs assemble on every
// build, and shelling out to `docker build` (plus the Angular/Keycloakify theme build
// feeding it) there makes editing crawl. Image builds are always explicit, and always
// come from mise — `mise dev:keycloak:build`.
