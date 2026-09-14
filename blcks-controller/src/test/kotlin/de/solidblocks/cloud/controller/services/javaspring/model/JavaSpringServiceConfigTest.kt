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
            metrics = JavaSpringServiceConfig.JMX_EXPORTER,
            environment = mapOf("SPRING_PROFILES_ACTIVE" to "prod", "JAVA_OPTS" to "-Xmx512m"),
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
        document[JavaSpringServiceConfig.METRICS] shouldBe JavaSpringServiceConfig.JMX_EXPORTER
        document[JavaSpringServiceConfig.ENVIRONMENT] shouldBe mapOf("SPRING_PROFILES_ACTIVE" to "prod", "JAVA_OPTS" to "-Xmx512m")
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
        // nothing selected in the dropdown, which installs no exporter
        parsed.metrics shouldBe ""
        parsed.environment shouldBe emptyMap()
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
                    JavaSpringServiceConfig.METRICS to "an-exporter-nobody-has",
                    JavaSpringServiceConfig.ENVIRONMENT to mapOf("PORT" to 8080, 7 to "seven", "EMPTY" to null),
                    JavaSpringServiceConfig.LINKS to listOf(mapOf(ServiceLinkConfigurationOption.SERVICE to "nope")),
                ),
            )

        parsed.artifact.shouldBeNull()
        parsed.ports shouldBe listOf(JavaSpringPort(80, "http"))
        // an exporter this controller cannot install reads as none, not as one it would try to
        parsed.metrics shouldBe ""
        // a value reads as its text, an entry without a name is dropped
        parsed.environment shouldBe mapOf("PORT" to "8080", "EMPTY" to "")
        parsed.links shouldBe emptyList()
    }

    @Test
    fun `an environment that is not an object reads as no variables`() {
        JavaSpringServiceConfig.from(mapOf(JavaSpringServiceConfig.ENVIRONMENT to "A=b")).environment shouldBe emptyMap()
        JavaSpringServiceConfig.from(mapOf(JavaSpringServiceConfig.ENVIRONMENT to listOf("A"))).environment shouldBe emptyMap()
    }
}
