package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.base.entities.DomainId
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class PagesServiceConfigTest {
    private val domain = DomainId(UUID.randomUUID())

    @Test
    fun `a configuration survives the round trip through the stored document`() {
        val config = PagesServiceConfig(listOf(domain))

        PagesServiceConfig.from(config.toConfiguration()) shouldBe config
        config.toConfiguration()[PagesServiceConfig.DOMAINS] shouldBe listOf(domain.uuid.toString())
    }

    @Test
    fun `an entry that is not an id is reported rather than read`() {
        val configuration = mapOf(PagesServiceConfig.DOMAINS to listOf(domain.uuid.toString(), "nope"))

        PagesServiceConfig.from(configuration).domains shouldBe listOf(domain)
        PagesServiceConfig.malformedDomainIds(configuration) shouldBe listOf("nope")
    }

    @Test
    fun `an update that did not touch the domains has none to check`() {
        PagesServiceConfig.hasDomains(emptyMap()) shouldBe false
        PagesServiceConfig.hasDomains(mapOf(PagesServiceConfig.DOMAINS to emptyList<String>())) shouldBe true
    }
}
