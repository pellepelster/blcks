package de.solidblocks.cloud.backend.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

class JavaSpringArtifactLayoutTest {
    @Test
    fun `a jar whose manifest names a main class is an executable jar`() {
        val jar =
            zip(
                "META-INF/" to "",
                "META-INF/MANIFEST.MF" to manifest("Main-Class" to "com.example.Application"),
                "com/example/Application.class" to "bytecode",
            )

        javaSpringArtifactLayout(jar) shouldBe JavaSpringArtifactLayout.ExecutableJar
    }

    @Test
    fun `a spring boot fat jar is an executable jar`() {
        val jar =
            zip(
                "META-INF/MANIFEST.MF" to
                    manifest(
                        "Main-Class" to "org.springframework.boot.loader.launch.JarLauncher",
                        "Start-Class" to "com.example.Application",
                    ),
                "BOOT-INF/classes/com/example/Application.class" to "bytecode",
                "BOOT-INF/lib/spring-core.jar" to "nested jar",
            )

        javaSpringArtifactLayout(jar) shouldBe JavaSpringArtifactLayout.ExecutableJar
    }

    @Test
    fun `a jar with a manifest but no main class has no entry point`() {
        val jar =
            zip(
                "META-INF/MANIFEST.MF" to manifest("Implementation-Title" to "library"),
                "com/example/Library.class" to "bytecode",
            )

        javaSpringArtifactLayout(jar) shouldBe JavaSpringArtifactLayout.NoEntryPoint
    }

    @Test
    fun `a jar without a manifest has no entry point`() {
        javaSpringArtifactLayout(zip("com/example/Library.class" to "bytecode")) shouldBe
            JavaSpringArtifactLayout.NoEntryPoint
    }

    @Test
    fun `a gradle distribution with a versioned root directory is a distribution`() {
        val dist =
            zip(
                "myapp-1.2.3/" to "",
                "myapp-1.2.3/bin/" to "",
                "myapp-1.2.3/bin/myapp" to "#!/bin/sh",
                "myapp-1.2.3/bin/myapp.bat" to "@echo off",
                "myapp-1.2.3/lib/" to "",
                "myapp-1.2.3/lib/myapp-1.2.3.jar" to "jar",
            )

        javaSpringArtifactLayout(dist) shouldBe JavaSpringArtifactLayout.Distribution
    }

    @Test
    fun `a gradle distribution with an unversioned root directory is a distribution`() {
        val dist =
            zip(
                "myapp/bin/myapp" to "#!/bin/sh",
                "myapp/lib/myapp.jar" to "jar",
            )

        javaSpringArtifactLayout(dist) shouldBe JavaSpringArtifactLayout.Distribution
    }

    @Test
    fun `a distribution whose only start script is the windows one has no entry point`() {
        val dist =
            zip(
                "myapp/bin/myapp.bat" to "@echo off",
                "myapp/lib/myapp.jar" to "jar",
            )

        javaSpringArtifactLayout(dist) shouldBe JavaSpringArtifactLayout.NoEntryPoint
    }

    @Test
    fun `a distribution without a lib directory has no entry point`() {
        javaSpringArtifactLayout(zip("myapp/bin/myapp" to "#!/bin/sh")) shouldBe
            JavaSpringArtifactLayout.NoEntryPoint
    }

    @Test
    fun `an archive holding two top level directories is not a distribution`() {
        val archive =
            zip(
                "myapp/bin/myapp" to "#!/bin/sh",
                "other/lib/myapp.jar" to "jar",
            )

        javaSpringArtifactLayout(archive) shouldBe JavaSpringArtifactLayout.NoEntryPoint
    }

    @Test
    fun `content that is not a zip is not an archive`() {
        javaSpringArtifactLayout(ByteArrayInputStream("jar bytes".toByteArray())) shouldBe
            JavaSpringArtifactLayout.NotAnArchive
    }

    @Test
    fun `an archive without entries is not an archive`() {
        javaSpringArtifactLayout(zip()) shouldBe JavaSpringArtifactLayout.NotAnArchive
    }
}
