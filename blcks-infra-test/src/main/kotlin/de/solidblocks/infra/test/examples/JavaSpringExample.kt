package de.solidblocks.infra.test.examples

import de.solidblocks.utils.runProcess
import java.nio.file.Files
import java.nio.file.Path

object JavaSpringExample {
    data class Artifacts(
        val jar: Path,
        val distZip: Path,
    )

    @Synchronized
    fun ensureBuilt(): Artifacts {
        val exampleDir = exampleDir()
        val jar = exampleDir.resolve("build/libs/java-spring-wuphf.jar")
        val distZip = exampleDir.resolve("build/distributions/java-spring-wuphf.zip")

        if (!Files.exists(jar) || !Files.exists(distZip)) {
            val result = runProcess(listOf("./gradlew", "--quiet", "bootJar", "dist"), directory = exampleDir.toFile())
            check(result.exitCode == 0) { "building the java-spring-wuphf example in $exampleDir failed (exit ${result.exitCode})" }
        }

        check(Files.exists(jar)) { "expected the example jar at $jar" }
        check(Files.exists(distZip)) { "expected the example distribution at $distZip" }
        return Artifacts(jar, distZip)
    }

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
