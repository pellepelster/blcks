package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The ports each stand or fall on the option's own rules (covered beside it); what a service adds
 * is the rule across them - a machine cannot listen twice on the same port and protocol.
 */
@BackendServiceTest
@DisableJobs
class JavaSpringServicePortsTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
    ) {
        private fun ports(vararg ports: Pair<String, String>) =
            mapOf(JavaSpringServiceConfig.PORTS to ports.map { mapOf("port" to it.first, "protocol" to it.second) })

        @Test
        fun `distinct ports are accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService
                .validateOnUpdate(service, ports("8080" to "tcp", "9090" to "tcp"))
                .shouldBeEmpty()
        }

        @Test
        fun `the same port on both protocols is accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService
                .validateOnUpdate(service, ports("8080" to "tcp", "8080" to "udp"))
                .shouldBeEmpty()
        }

        @Test
        fun `a port listed twice is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, ports("8080" to "tcp", "8080" to "tcp"))

            errors shouldHaveSize 1
            errors.first().code shouldBe ErrorCodes.DUPLICATE_VALUE
            errors.first().field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `no ports at all are accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService.validateOnUpdate(service, emptyMap()).shouldBeEmpty()
        }

        @Test
        fun `a new service listens on 8080 over http`() {
            javaSpringService.defaultConfiguration(emptyMap())[JavaSpringServiceConfig.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http"))
        }

        @Test
        fun `the default port is one the option accepts`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service
            val seeded = javaSpringService.defaultConfiguration(emptyMap())

            javaSpringService.validateOnUpdate(service, seeded).shouldBeEmpty()
        }

        @Test
        fun `ports named on create are kept`() {
            val own = ports("9090" to "tcp")

            javaSpringService.defaultConfiguration(own)[JavaSpringServiceConfig.PORTS] shouldBe own[JavaSpringServiceConfig.PORTS]
        }

        @Test
        fun `an explicitly empty port list is kept`() {
            val none = mapOf<String, Any>(JavaSpringServiceConfig.PORTS to emptyList<Map<String, Any>>())

            javaSpringService.defaultConfiguration(none)[JavaSpringServiceConfig.PORTS] shouldBe emptyList<Map<String, Any>>()
        }

        @Test
        fun `seeding leaves the rest of the configuration alone`() {
            javaSpringService.defaultConfiguration(mapOf("name" to "app"))["name"] shouldBe "app"
        }
    }
