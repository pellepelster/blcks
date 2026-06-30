package de.solidblocks.cloud.model.config

import de.solidblocks.base.SolidblocksBaseConfiguration
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.core")
data class SolidblocksCoreConfiguration(
    val sshAdminKey: String?,
    val diffCheckInterval: Int = 30,
    val healthCheckInterval: Int = 30,
) {
    fun sshAdminKeyWithDefault(baseConfiguration: SolidblocksBaseConfiguration) =
        sshAdminKey ?: "blcks-${baseConfiguration.instance}-admin"
}
