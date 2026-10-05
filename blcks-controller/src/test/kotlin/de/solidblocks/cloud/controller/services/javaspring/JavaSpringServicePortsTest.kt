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

@BackendServiceTest
@DisableJobs
class JavaSpringServicePortsTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
    ) {
        private fun ports(vararg ports: Pair<String, String>) =
            mapOf(JavaSpringServiceConfig.PORTS to ports.map { mapOf("port" to it.first, "protocol" to it.second) })

        private fun publicPorts(vararg ports: Triple<String, String, Boolean>) =
            mapOf(
                JavaSpringServiceConfig.PORTS to
                    ports.map { mapOf("port" to it.first, "protocol" to it.second, "public" to it.third) },
            )

        @Test
        fun `the one port a service declares is accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService.validateOnUpdate(service, ports("8080" to "tcp")).shouldBeEmpty()
        }

        @Test
        fun `a second port is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, ports("8080" to "tcp", "9090" to "tcp"))

            errors shouldHaveSize 1
            errors.first().code shouldBe ErrorCodes.MAX
            errors.first().field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `a service left with no port at all is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, mapOf(JavaSpringServiceConfig.PORTS to emptyList<Any>()))

            errors shouldHaveSize 1
            errors.first().code shouldBe ErrorCodes.MIN
            errors.first().field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `the same port on both protocols is not a duplicate`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, ports("8080" to "tcp", "8080" to "http"))

            errors.map { it.code } shouldBe listOf(ErrorCodes.MAX)
        }

        @Test
        fun `a port listed twice is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, ports("8080" to "tcp", "8080" to "tcp"))

            errors.filter { it.code == ErrorCodes.DUPLICATE_VALUE } shouldHaveSize 1
            errors.first { it.code == ErrorCodes.DUPLICATE_VALUE }.field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `one public port is accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService
                .validateOnUpdate(service, publicPorts(Triple("8080", "http", true)))
                .shouldBeEmpty()
        }

        @Test
        fun `a second public port is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors =
                javaSpringService.validateOnUpdate(
                    service,
                    publicPorts(Triple("8080", "http", true), Triple("9090", "http", true)),
                )

            errors.filter { it.code == ErrorCodes.DUPLICATE_VALUE } shouldHaveSize 1
            errors.first { it.code == ErrorCodes.DUPLICATE_VALUE }.field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `a public port that is not http is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, publicPorts(Triple("6379", "tcp", true)))

            errors shouldHaveSize 1
            errors.first().code shouldBe ErrorCodes.INVALID_VALUE
            errors.first().field shouldBe JavaSpringServiceConfig.PORTS
        }

        @Test
        fun `a port row with no public flag is not public`() {
            JavaSpringServiceConfig
                .from(ports("8080" to "http"))
                .ports
                .single()
                .public shouldBe false
        }

        @Test
        fun `a configuration that names no ports is accepted`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            javaSpringService.validateOnUpdate(service, emptyMap()).shouldBeEmpty()
        }

        @Test
        fun `a new service listens on 8080 over http`() {
            javaSpringService.defaultConfiguration(emptyMap())[JavaSpringServiceConfig.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http", "public" to true))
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
