package de.solidblocks.cloud.admin.cli.auth

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class CredentialsStoreTest {
    private val credentials =
        StoredCredentials(
            serverUrl = "http://localhost:8081",
            realm = "blcks",
            clientId = "blcks-cli",
            accessToken = "the-access-token",
            refreshToken = "the-refresh-token",
        )

    @Test
    fun `save load and delete round-trip the credentials`(
        @TempDir tempDir: Path,
    ) {
        val store = CredentialsStore(tempDir.resolve("nested").resolve("credentials.json"))

        store.load().shouldBeNull()

        store.save(credentials)
        store.load() shouldBe credentials

        store.delete() shouldBe true
        store.load().shouldBeNull()
    }

    @Test
    fun `the credentials file is only readable by the owner`(
        @TempDir tempDir: Path,
    ) {
        val path = tempDir.resolve("credentials.json")

        CredentialsStore(path).save(credentials)

        Files.getPosixFilePermissions(path) shouldBe PosixFilePermissions.fromString("rw-------")
    }
}
