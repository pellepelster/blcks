package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class JavaSpringServiceConfigTest {
    private val artifact = ArtifactId(UUID.randomUUID())
    private val target = ServiceId(UUID.randomUUID())

    private val config =
        JavaSpringServiceConfig(
            artifact = artifact,
            ports = listOf(JavaSpringPort(8080, "http", public = true), JavaSpringPort(9090, "tcp")),
            structuredLogging = true,
            links = listOf(ServiceLinkConfiguration(target, setOf("connection", "admin"))),
        )

    @Test
    fun `a configuration survives the round trip through the stored document`() {
        JavaSpringServiceConfig.from(config.toConfiguration()) shouldBe config
    }

    @Test
    fun `the document keeps option values as the editor writes them`() {
        val document = config.toConfiguration()

        document[JavaSpringServiceConfig.ARTIFACT] shouldBe artifact.uuid.toString()
        document[JavaSpringServiceConfig.PORTS] shouldBe
            listOf(
                mapOf("port" to "8080", "protocol" to "http", "public" to true),
                mapOf("port" to "9090", "protocol" to "tcp", "public" to false),
            )
        document[JavaSpringServiceConfig.LINKS] shouldBe
            listOf(
                mapOf(
                    ServiceLinkConfigurationOption.SERVICE to target.uuid.toString(),
                    ServiceLinkConfigurationOption.GROUPS to listOf("connection", "admin"),
                ),
            )
    }

    @Test
    fun `an empty document reads as a service with nothing selected`() {
        val parsed = JavaSpringServiceConfig.from(emptyMap())

        parsed.artifact.shouldBeNull()
        parsed.ports shouldBe emptyList()
        parsed.structuredLogging shouldBe false
        parsed.links shouldBe emptyList()
    }

    /** What the option validation reports is left out here rather than failing the read. */
    @Test
    fun `an entry that is not what it should be is left out`() {
        val parsed =
            JavaSpringServiceConfig.from(
                mapOf(
                    JavaSpringServiceConfig.ARTIFACT to "not-a-uuid",
                    JavaSpringServiceConfig.PORTS to listOf(mapOf("port" to "eighty"), "junk", mapOf("port" to "80", "protocol" to "http")),
                    JavaSpringServiceConfig.LINKS to listOf(mapOf(ServiceLinkConfigurationOption.SERVICE to "nope")),
                ),
            )

        parsed.artifact.shouldBeNull()
        parsed.ports shouldBe listOf(JavaSpringPort(80, "http"))
        parsed.links shouldBe emptyList()
    }
}
