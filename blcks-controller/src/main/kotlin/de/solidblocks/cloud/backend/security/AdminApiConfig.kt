package de.solidblocks.cloud.backend.security

import de.solidblocks.base.RandomSecrets
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * Supplies the [AdminApiToken] the admin api authenticates against.
 *
 * A deployed environment sets it in `BLCKS_ADMIN_TOKEN`. Without one the controller generates a
 * token only a local developer can read. The token is a secret and never goes into the log, so it
 * is written to [tokenPath], readable by the process user alone, and the log names that location.
 */
@Configuration
@EnableConfigurationProperties(SolidblocksAdminConfiguration::class)
class AdminApiConfig(
    private val tokenPath: Path,
) {
    /** Spring uses this constructor, tests give a path of their own. */
    constructor() : this(defaultTokenPath())

    private val logger = KotlinLogging.logger {}

    @Bean
    fun adminApiToken(properties: SolidblocksAdminConfiguration): AdminApiToken {
        val configured = properties.token?.takeIf { it.isNotBlank() }
        val token = configured ?: RandomSecrets.urlSafeToken().also(::writeGeneratedToken)

        return AdminApiToken(token)
    }

    /**
     * Writes the generated token to [tokenPath], readable by the owner only. A failed write is not
     * fatal: the controller starts and admin calls fail until `BLCKS_ADMIN_TOKEN` is set. The token
     * stays out of the log either way.
     */
    private fun writeGeneratedToken(token: String) {
        val written =
            runCatching {
                Files.createDirectories(tokenPath.parent)
                // Make the file empty, and restrict it before the token goes in, so that other
                // users can never read it. Some filesystems (e.g. Windows) do not support posix
                // permissions, there this is a best effort.
                Files.deleteIfExists(tokenPath)
                Files.createFile(tokenPath)
                runCatching { Files.setPosixFilePermissions(tokenPath, PosixFilePermissions.fromString("rw-------")) }
                Files.writeString(tokenPath, token)
            }

        written.fold(
            onSuccess = {
                logger.warn {
                    "no admin api token configured, generated a random one and wrote it to '$tokenPath', " +
                        "set BLCKS_ADMIN_TOKEN to configure one"
                }
            },
            onFailure = { exception ->
                logger.warn(exception) {
                    "no admin api token configured, generated a random one but could not write it to '$tokenPath', " +
                        "set BLCKS_ADMIN_TOKEN to configure one"
                }
            },
        )
    }

    companion object {
        /** `~/.config/blcks/admin-api-token`, adjacent to the credentials that the admin cli keeps. */
        fun defaultTokenPath(): Path = Path.of(System.getProperty("user.home"), ".config", "blcks", "admin-api-token")
    }
}
