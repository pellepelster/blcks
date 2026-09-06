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
 * is the rules across them - a machine cannot listen twice on the same port and protocol, and one
 * domain reaches one public port.
 *
 * A service declares exactly one port, so a list that shows a rule across two ports is refused for
 * its length as well. The rules run beside the length rather than after it, so each is still what
 * these tests read - they assert the code they are about is among the errors, not that it is the
 * only one.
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

        /** The same rows, each with the public flag the caller states. */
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

        /** One port for now; the list is what a service listening on several will grow into. */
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

        /** The pair is the port: the same number on two protocols is two ports, not one twice. */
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

        /** One domain reaches one port, so a second public port could never be served. */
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

        /** The web server in front speaks http, and would answer a tcp port as http. */
        @Test
        fun `a public port that is not http is rejected`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service

            val errors = javaSpringService.validateOnUpdate(service, publicPorts(Triple("6379", "tcp", true)))

            errors shouldHaveSize 1
            errors.first().code shouldBe ErrorCodes.INVALID_VALUE
            errors.first().field shouldBe JavaSpringServiceConfig.PORTS
        }

        /** A row stored before the flag existed is not public, and is not made one by reading it. */
        @Test
        fun `a port row with no public flag is not public`() {
            JavaSpringServiceConfig
                .from(ports("8080" to "http"))
                .ports
                .single()
                .public shouldBe false
        }

        /**
         * Absent is not empty. A configuration that names no ports says nothing about them - the
         * update merges over the stored ones, which is how a caller selects a jar without
         * repeating the port. An empty list, which says the service listens nowhere, is refused.
         */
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
