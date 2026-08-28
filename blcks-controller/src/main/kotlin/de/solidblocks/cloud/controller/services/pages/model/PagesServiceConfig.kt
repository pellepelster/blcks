package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.base.entities.DomainId
import java.util.UUID

data class PagesServiceConfig(
    val domains: List<DomainId>,
) {
    fun toConfiguration(): Map<String, Any> = mapOf(DOMAINS to domains.map { it.uuid.toString() })

    companion object {
        const val DOMAINS = "domains"

        fun from(configuration: Map<String, Any?>) =
            PagesServiceConfig(rawDomains(configuration).mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.map(::DomainId))

        fun malformedDomainIds(configuration: Map<String, Any?>): List<String> =
            rawDomains(configuration).filter { runCatching { UUID.fromString(it) }.isFailure }

        fun hasDomains(configuration: Map<String, Any?>) = configuration.containsKey(DOMAINS)

        private fun rawDomains(configuration: Map<String, Any?>): List<String> =
            (configuration[DOMAINS] as? List<*>).orEmpty().mapNotNull { it as? String }
    }
}
