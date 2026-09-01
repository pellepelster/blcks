package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.controller.service.model.EnvironmentEntityListConfigurationOption.Companion.ENTITY
import de.solidblocks.cloud.controller.service.model.EnvironmentEntityListConfigurationOption.Companion.ENVIRONMENT
import java.util.UUID

/** One domain and the environment it is served in. */
data class DomainAssignmentConfig(
    val domain: DomainId,
    val environment: EnvironmentId,
)

data class PagesServiceConfig(
    val domains: List<DomainAssignmentConfig>,
) {
    fun toConfiguration(): Map<String, Any> =
        mapOf(
            DOMAINS to
                domains.map {
                    mapOf(ENTITY to it.domain.uuid.toString(), ENVIRONMENT to it.environment.uuid.toString())
                },
        )

    companion object {
        const val DOMAINS = "domains"

        fun from(configuration: Map<String, Any?>) =
            PagesServiceConfig(
                rawDomains(configuration).mapNotNull { entry ->
                    val domain = entry.uuid(ENTITY) ?: return@mapNotNull null
                    val environment = entry.uuid(ENVIRONMENT) ?: return@mapNotNull null
                    DomainAssignmentConfig(DomainId(domain), EnvironmentId(environment))
                },
            )

        fun hasDomains(configuration: Map<String, Any?>) = configuration.containsKey(DOMAINS)

        private fun rawDomains(configuration: Map<String, Any?>): List<Map<*, *>> =
            (configuration[DOMAINS] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }

        private fun Map<*, *>.uuid(key: String): UUID? = runCatching { UUID.fromString(this[key] as? String) }.getOrNull()
    }
}
