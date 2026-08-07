package de.solidblocks.cloud.admin.cli.auth

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

data class StoredCredentials(
    val serverUrl: String,
    val realm: String,
    val clientId: String,
    val accessToken: String,
    val refreshToken: String?,
)

/**
 * Persists the CLI login credentials as json, restricted to owner-only access — the file carries
 * the refresh token, which is a long-lived login. Defaults to `~/.config/blcks/credentials.json`.
 */
class CredentialsStore(
    private val path: Path = defaultPath(),
) {
    private val objectMapper = jacksonObjectMapper()

    fun save(credentials: StoredCredentials) {
        Files.createDirectories(path.parent)
        Files.writeString(path, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(credentials))
        // Posix permissions are unsupported on some filesystems (e.g. Windows); best effort there.
        runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------")) }
    }

    fun load(): StoredCredentials? =
        if (Files.exists(path)) {
            objectMapper.readValue(Files.readString(path))
        } else {
            null
        }

    fun delete(): Boolean = Files.deleteIfExists(path)

    companion object {
        fun defaultPath(): Path = Path.of(System.getProperty("user.home"), ".config", "blcks", "credentials.json")
    }
}
