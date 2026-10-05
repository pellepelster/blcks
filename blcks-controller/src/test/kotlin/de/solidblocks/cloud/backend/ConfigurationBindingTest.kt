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

        @Test
        fun `the urls a machine reports to are built from the bound base address`() {
            apiAddresses.ansibleEventsUrl shouldBe "http://api.bound.example.internal/api/v1/ansible/events"
            apiAddresses.cycloneDxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/cyclonedx"
            apiAddresses.spdxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/spdx"
        }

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

        @Test
        fun `the takeout request limit binds under solidblocks takeout request-limit`() {
            takeout.requestLimit shouldBe RateLimit(4, Duration.ofMinutes(30))
        }

        @Test
        fun `the takeout request limit defaults to one export every fifteen minutes`() {
            SolidblocksTakeoutConfiguration().requestLimit shouldBe RateLimit(1, Duration.ofMinutes(15))
        }

        @Test
        fun `a registration limit binds under solidblocks registration rate-limit`() {
            registration.rateLimit.register shouldBe RateLimit(7, Duration.ofHours(2))
            registration.rateLimit.registerPerEmail shouldBe RegistrationProperties.RateLimits().registerPerEmail
        }
    }
