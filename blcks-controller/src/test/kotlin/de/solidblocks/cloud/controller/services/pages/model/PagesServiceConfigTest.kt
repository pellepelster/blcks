package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.EnvironmentId
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class PagesServiceConfigTest {
    private val domain = DomainId(UUID.randomUUID())
    private val environment = EnvironmentId(UUID.randomUUID())
    private val assignment = DomainAssignmentConfig(domain, environment)

    @Test
    fun `a configuration survives the round trip through the stored document`() {
        val config = PagesServiceConfig(listOf(assignment))

        PagesServiceConfig.from(config.toConfiguration()) shouldBe config
        config.toConfiguration()[PagesServiceConfig.DOMAINS] shouldBe
            listOf(mapOf("entity" to domain.uuid.toString(), "environment" to environment.uuid.toString()))
    }

    @Test
    fun `an entry that is not a pair of ids is dropped rather than read`() {
        val configuration =
            mapOf(
                PagesServiceConfig.DOMAINS to
                    listOf(
                        mapOf("entity" to domain.uuid.toString(), "environment" to environment.uuid.toString()),
                        mapOf("entity" to "nope", "environment" to environment.uuid.toString()),
                        mapOf("entity" to domain.uuid.toString()),
                        "not an object",
                    ),
            )

        PagesServiceConfig.from(configuration).domains shouldBe listOf(assignment)
    }

    @Test
    fun `an update that did not touch the domains has none to check`() {
        PagesServiceConfig.hasDomains(emptyMap()) shouldBe false
        PagesServiceConfig.hasDomains(mapOf(PagesServiceConfig.DOMAINS to emptyList<String>())) shouldBe true
    }
}
