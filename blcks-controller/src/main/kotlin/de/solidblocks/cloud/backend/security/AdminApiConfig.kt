package de.solidblocks.cloud.backend.security

import de.solidblocks.base.RandomSecrets
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

@Configuration
@EnableConfigurationProperties(SolidblocksAdminConfiguration::class)
class AdminApiConfig(
    private val tokenPath: Path,
) {
    constructor() : this(defaultTokenPath())

    private val logger = KotlinLogging.logger {}

    @Bean
    fun adminApiToken(properties: SolidblocksAdminConfiguration): AdminApiToken {
        val configured = properties.token?.takeIf { it.isNotBlank() }
        val token = configured ?: RandomSecrets.urlSafeToken().also(::writeGeneratedToken)

        return AdminApiToken(token)
    }

    private fun writeGeneratedToken(token: String) {
        val written =
            runCatching {
                Files.createDirectories(tokenPath.parent)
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
        fun defaultTokenPath(): Path = Path.of(System.getProperty("user.home"), ".config", "blcks", "admin-api-token")
    }
}
