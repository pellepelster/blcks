package de.solidblocks.cloud.controller.services.javaspring
import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.controller.service.manifest
import de.solidblocks.cloud.controller.service.zip
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

private fun JavaSpringFileType.shouldBeUnrunnable() =
    shouldBeInstanceOf<JavaSpringFileType.Error>().code shouldBe ErrorCodes.UNRUNNABLE_ARTIFACT

private fun JavaSpringFileType.shouldBeNoArchive() =
    shouldBeInstanceOf<JavaSpringFileType.Error>().code shouldBe ErrorCodes.INVALID_ARTIFACT

/**
 * A manifest of about [bytes] bytes, made of short lines: the JDK parser refuses a single line
 * over 512 bytes on its own, so long padding would pass the tests for the wrong reason.
 */
private fun paddedManifest(bytes: Int): String {
    val line = { n: Int -> "X-Pad-%08d: ${"a".repeat(40)}\r\n".format(n) }
    val lines = bytes / line(0).length
    val padding = (0 until lines).joinToString("", transform = line)
    return "Manifest-Version: 1.0\r\nMain-Class: com.example.Application\r\n$padding\r\n"
}

private const val MANIFEST_LIMIT = 256 * 1024

class JavaSpringFileTypeTest {
    @Test
    fun `a jar whose manifest names a main class is an executable jar`() {
        val jar =
            zip(
                "META-INF/" to "",
                "META-INF/MANIFEST.MF" to manifest("Main-Class" to "com.example.Application"),
                "com/example/Application.class" to "bytecode",
            )

        detectFileType(jar) shouldBe JavaSpringFileType.Jar("com.example.Application")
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

        detectFileType(jar) shouldBe JavaSpringFileType.Jar("org.springframework.boot.loader.launch.JarLauncher")
    }

    @Test
    fun `a jar with a manifest but no main class has no entry point`() {
        val jar =
            zip(
                "META-INF/MANIFEST.MF" to manifest("Implementation-Title" to "library"),
                "com/example/Library.class" to "bytecode",
            )

        detectFileType(jar).shouldBeUnrunnable()
    }

    @Test
    fun `a manifest larger than the limit is refused`() {
        // deflate packs the repeated lines into a few kilobytes, so the archive is small
        val jar = zip("META-INF/MANIFEST.MF" to paddedManifest(4 * MANIFEST_LIMIT))

        detectFileType(jar).shouldBeUnrunnable()
    }

    @Test
    fun `a manifest under the limit is read`() {
        val jar = zip("META-INF/MANIFEST.MF" to paddedManifest(MANIFEST_LIMIT - 4096))

        detectFileType(jar) shouldBe JavaSpringFileType.Jar("com.example.Application")
    }

    @Test
    fun `a jar without a manifest has no entry point`() {
        detectFileType(zip("com/example/Library.class" to "bytecode")).shouldBeUnrunnable()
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

        detectFileType(dist) shouldBe JavaSpringFileType.Dist("myapp-1.2.3/bin/myapp")
    }

    @Test
    fun `a gradle distribution with an unversioned root directory is a distribution`() {
        val dist =
            zip(
                "myapp/bin/myapp" to "#!/bin/sh",
                "myapp/lib/myapp.jar" to "jar",
            )

        detectFileType(dist) shouldBe JavaSpringFileType.Dist("myapp/bin/myapp")
    }

    @Test
    fun `a distribution whose only start script is the windows one has no entry point`() {
        val dist =
            zip(
                "myapp/bin/myapp.bat" to "@echo off",
                "myapp/lib/myapp.jar" to "jar",
            )

        detectFileType(dist).shouldBeUnrunnable()
    }

    @Test
    fun `a distribution without a lib directory has no entry point`() {
        detectFileType(zip("myapp/bin/myapp" to "#!/bin/sh")).shouldBeUnrunnable()
    }

    @Test
    fun `a start script that would leave the service directory has no entry point`() {
        // the path becomes the unit's ExecStart, and the archive comes from the tenant
        val dist =
            zip(
                "../bin/myapp" to "#!/bin/sh",
                "../lib/myapp.jar" to "jar",
            )

        detectFileType(dist).shouldBeUnrunnable()
    }

    @Test
    fun `a start script that systemd would not read as one path has no entry point`() {
        // a space starts a further argument, '%' starts a specifier
        detectFileType(zip("myapp/bin/my app" to "#!/bin/sh", "myapp/lib/myapp.jar" to "jar"))
            .shouldBeUnrunnable()
        detectFileType(zip("myapp/bin/%h" to "#!/bin/sh", "myapp/lib/myapp.jar" to "jar"))
            .shouldBeUnrunnable()
    }

    @Test
    fun `an archive holding two top level directories is not a distribution`() {
        val archive =
            zip(
                "myapp/bin/myapp" to "#!/bin/sh",
                "other/lib/myapp.jar" to "jar",
            )

        detectFileType(archive).shouldBeUnrunnable()
    }

    @Test
    fun `content that is not a zip is not an archive`() {
        detectFileType(ByteArrayInputStream("jar bytes".toByteArray())).shouldBeNoArchive()
    }

    @Test
    fun `an archive without entries is not an archive`() {
        detectFileType(zip()).shouldBeNoArchive()
    }
}
