package de.solidblocks.cloud.backend

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.ratelimit.RateLimit
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.register.RegistrationProperties
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Duration

/**
 * The prefixes the addresses and takeout settings moved to, asserted against values only this test
 * sets, because a mistyped prefix would leave the type on its defaults.
 *
 * The addresses are set under the variable names a deployed environment passes
 * (environments/modules/ansible/site.yml), not their canonical property names, so the whole chain
 * is covered: the variable name, the `${...}` placeholder in application.yml, and the prefix the
 * type binds from. A variable matching no property is dropped without a log line.
 */
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    properties = [
        "BLCKS_CONTROLLER_LOCAL_ADDRESS=http://bound.example.internal:9090",
        "BLCKS_CONTROLLER_BASE_ADDRESS=api.bound.example.internal",
        "BLCKS_CONTROLLER_IP_ADDRESSES_V4=198.51.100.7",
        "solidblocks.takeout.interval=11",
        "solidblocks.takeout.retention-days=3",
        "solidblocks.takeout.request-limit.capacity=4",
        "solidblocks.takeout.request-limit.window=30m",
        "solidblocks.registration.rate-limit.register.capacity=7",
        "solidblocks.registration.rate-limit.register.window=2h",
        "solidblocks.limits.environments-per-tenant=5",
        "solidblocks.limits.servers-per-environment=9",
    ],
)
@ActiveProfiles(TEST_PROFILE)
@DisableJobs
class ConfigurationBindingTest
    @Autowired
    constructor(
        private val addresses: SolidblocksAddressesConfiguration,
        private val apiAddresses: SolidblocksApiAddresses,
        private val takeout: SolidblocksTakeoutConfiguration,
        private val registration: RegistrationProperties,
        private val limits: SolidblocksLimitsConfiguration,
    ) {
        @Test
        fun `the addresses bind from the variables a deployed environment sets`() {
            addresses.localAddress shouldBe "http://bound.example.internal:9090"
            addresses.effectiveIpAddressesV4 shouldBe listOf("198.51.100.7")
            addresses.baseAddress shouldBe "api.bound.example.internal"
        }

        /**
         * The whole chain the machines depend on, asserted on the urls: a base address that bound
         * to nothing would leave these naming a loopback, so a machine would post to itself. The
         * test profile serves plain http.
         */
        @Test
        fun `the urls a machine reports to are built from the bound base address`() {
            apiAddresses.ansibleEventsUrl shouldBe "http://api.bound.example.internal/api/v1/ansible/events"
            apiAddresses.cycloneDxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/cyclonedx"
            apiAddresses.spdxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/spdx"
        }

        /**
         * By property name and not through `BLCKS_MAX_ENVIRONMENTS_PER_TENANT` and
         * `BLCKS_MAX_SERVERS_PER_ENVIRONMENT`, unlike the addresses above: the test profile pins
         * both limits (application-test.yml), which wins over the placeholder in application.yml
         * that reads those variables, so a variable set here would reach nothing. What is asserted
         * is the prefix, which a mistyped one would leave on the defaults.
         */
        @Test
        fun `the limits bind under solidblocks limits`() {
            limits.environmentsPerTenant shouldBe 5
            limits.serversPerEnvironment shouldBe 9
        }

        @Test
        fun `the takeout settings bind under solidblocks takeout`() {
            takeout.interval shouldBe 11
            takeout.retentionDays shouldBe 3
            takeout.staleMinutes shouldBe 60
        }

        /**
         * The same shape as a registration limit, and the same reason for testing it: two values
         * under a name of its own, which a mistyped key binds nothing of, leaving the brake on how
         * often a deployment may be exported at a default that looks deliberate.
         */
        @Test
        fun `the takeout request limit binds under solidblocks takeout request-limit`() {
            takeout.requestLimit shouldBe RateLimit(4, Duration.ofMinutes(30))
        }

        @Test
        fun `the takeout request limit defaults to one export every fifteen minutes`() {
            SolidblocksTakeoutConfiguration().requestLimit shouldBe RateLimit(1, Duration.ofMinutes(15))
        }

        /**
         * A limit is two values under a name of its own, a shape a mistyped key binds nothing of,
         * and a limit that binds nothing reads as the default. The local profile raises all five
         * this way (application-local.yml).
         */
        @Test
        fun `a registration limit binds under solidblocks registration rate-limit`() {
            registration.rateLimit.register shouldBe RateLimit(7, Duration.ofHours(2))
            registration.rateLimit.registerPerEmail shouldBe RegistrationProperties.RateLimits().registerPerEmail
        }
    }
