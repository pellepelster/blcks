package de.solidblocks.cloud.admin.cli.server

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class SshSessionTest {
    @Test
    fun `writes the key and a config naming the host, readable only by the owner`(
        @TempDir tempDir: Path,
    ) {
        SshSession.create("web-1", "192.0.2.10", "debian", "the-private-key", tempDir).use { session ->
            Files.readString(session.identityFile) shouldBe "the-private-key"
            Files.getPosixFilePermissions(session.identityFile) shouldBe PosixFilePermissions.fromString("rw-------")
            Files.getPosixFilePermissions(session.identityFile.parent) shouldBe PosixFilePermissions.fromString("rwx------")

            val config = Files.readString(session.configFile)
            config shouldContain "Host web-1"
            config shouldContain "HostName 192.0.2.10"
            config shouldContain "User debian"
            config shouldContain "IdentityFile ${session.identityFile}"

            session.command() shouldBe listOf("ssh", "-F", session.configFile.toString(), "web-1")
        }
    }

    @Test
    fun `removes everything when closed`(
        @TempDir tempDir: Path,
    ) {
        val session = SshSession.create("web-1", "192.0.2.10", "debian", "the-private-key", tempDir)
        val directory = session.identityFile.parent
        Files.exists(directory) shouldBe true

        session.close()

        Files.exists(directory) shouldBe false
    }
}
