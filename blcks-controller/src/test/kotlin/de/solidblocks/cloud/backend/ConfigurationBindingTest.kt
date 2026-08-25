package de.solidblocks.cloud.backend

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

/**
 * The prefixes the addresses and takeout settings moved to, asserted against values only this
 * test sets - a mistyped prefix would otherwise leave the type silently on its defaults.
 */
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    properties = [
        "solidblocks.addresses.local-address=http://bound.example.internal:9090",
        "solidblocks.addresses.ip-addresses-v4=198.51.100.7",
        "solidblocks.takeout.interval=11",
        "solidblocks.takeout.retention-days=3",
    ],
)
@ActiveProfiles(TEST_PROFILE)
@DisableJobs
class ConfigurationBindingTest
    @Autowired
    constructor(
        private val addresses: SolidblocksAddressesConfiguration,
        private val takeout: SolidblocksTakeoutConfiguration,
    ) {
        @Test
        fun `the addresses bind under solidblocks addresses`() {
            addresses.localAddress shouldBe "http://bound.example.internal:9090"
            addresses.effectiveIpAddressesV4 shouldBe listOf("198.51.100.7")
        }

        @Test
        fun `the takeout settings bind under solidblocks takeout`() {
            takeout.interval shouldBe 11
            takeout.retentionDays shouldBe 3
            takeout.staleMinutes shouldBe 60
        }
    }
