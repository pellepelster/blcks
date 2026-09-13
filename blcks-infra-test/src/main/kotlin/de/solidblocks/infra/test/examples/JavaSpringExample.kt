package de.solidblocks.infra.test.examples

import de.solidblocks.utils.runProcess
import java.nio.file.Files
import java.nio.file.Path

/**
 * The example application in `contrib/examples/java-spring-wuphf`, shared by every test
 * that deploys a real java service (the ansible `java_service` role tests, the
 * controller's java-spring service tests).
 */
object JavaSpringExample {
    data class Artifacts(
        /** The standalone (fat) jar, `build/libs/java-spring-wuphf.jar`. */
        val jar: Path,
        /** The `distZip` archive, `build/distributions/java-spring-wuphf.zip`. */
        val distZip: Path,
    )

    /**
     * Returns the example's artifacts, building them with the example's own gradle
     * wrapper when they do not exist yet. Existing artifacts are used as they are -
     * delete the example's `build` directory to force a rebuild.
     */
    @Synchronized
    fun ensureBuilt(): Artifacts {
        val exampleDir = exampleDir()
        val jar = exampleDir.resolve("build/libs/java-spring-wuphf.jar")
        val distZip = exampleDir.resolve("build/distributions/java-spring-wuphf.zip")

        if (!Files.exists(jar) || !Files.exists(distZip)) {
            // gradle locks the project directory, so concurrent test jvms
            // building at the same time serialize instead of clashing
            val result = runProcess(listOf("./gradlew", "--quiet", "bootJar", "dist"), directory = exampleDir.toFile())
            check(result.exitCode == 0) { "building the java-spring-wuphf example in $exampleDir failed (exit ${result.exitCode})" }
        }

        check(Files.exists(jar)) { "expected the example jar at $jar" }
        check(Files.exists(distZip)) { "expected the example distribution at $distZip" }
        return Artifacts(jar, distZip)
    }

    // tests run with the module directory as their working directory, so the
    // example is found by walking up to whatever directory contains it
    private fun exampleDir(): Path {
        var dir: Path? = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (dir != null) {
            val candidate = dir.resolve("contrib/examples/java-spring-wuphf")
            if (Files.isDirectory(candidate)) return candidate
            dir = dir.parent
        }
        error("contrib/examples/java-spring-wuphf not found above ${System.getProperty("user.dir")}")
    }
}
