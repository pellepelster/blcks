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
 * Supplies the [AdminApiToken] that the admin api authenticates against.
 *
 * A deployed environment sets the token in `BLCKS_ADMIN_TOKEN`. If no token is configured, the
 * controller generates one, which is only usable by a local developer that can read it. The token
 * is a secret and must never go into the log, because the log goes to the log store. Thus the
 * token is written to [tokenPath], a file that only the process user can read, and the log gets no
 * more than that location.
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
     * Writes the generated token to [tokenPath], with permissions for the owner only. A write that
     * fails is not fatal: the controller starts, and admin calls fail until `BLCKS_ADMIN_TOKEN` is
     * set. In all cases the token stays out of the log.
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
