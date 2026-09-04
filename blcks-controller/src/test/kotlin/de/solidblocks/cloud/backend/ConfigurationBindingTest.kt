package de.solidblocks.cloud.backend

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksApiAddresses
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
 *
 * The addresses are set here under the *variable* names a deployed environment passes
 * (environments/modules/ansible/site.yml), not their canonical property names, so this covers the
 * whole chain an environment depends on: the variable name, the `${...}` placeholder in
 * application.yml, and the prefix the type binds from. Asserting the canonical name alone does not
 * - it stays green while a deployed controller silently runs on the defaults, because a variable
 * matching no property is dropped without any log line.
 */
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    properties = [
        "BLCKS_CONTROLLER_LOCAL_ADDRESS=http://bound.example.internal:9090",
        "BLCKS_CONTROLLER_BASE_ADDRESS=api.bound.example.internal",
        "BLCKS_CONTROLLER_IP_ADDRESSES_V4=198.51.100.7",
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
        private val apiAddresses: SolidblocksApiAddresses,
        private val takeout: SolidblocksTakeoutConfiguration,
    ) {
        @Test
        fun `the addresses bind from the variables a deployed environment sets`() {
            addresses.localAddress shouldBe "http://bound.example.internal:9090"
            addresses.effectiveIpAddressesV4 shouldBe listOf("198.51.100.7")
            addresses.baseAddress shouldBe "api.bound.example.internal"
        }

        /**
         * The whole chain the machines depend on, asserted on the urls themselves: a base address
         * that bound to nothing would leave these naming a loopback, which is a machine posting to
         * itself. The test profile serves plain http.
         */
        @Test
        fun `the urls a machine reports to are built from the bound base address`() {
            apiAddresses.ansibleEventsUrl shouldBe "http://api.bound.example.internal/api/v1/ansible/events"
            apiAddresses.cycloneDxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/cyclonedx"
            apiAddresses.spdxReportUrl shouldBe "http://api.bound.example.internal/api/v1/syft/reports/spdx"
        }

        @Test
        fun `the takeout settings bind under solidblocks takeout`() {
            takeout.interval shouldBe 11
            takeout.retentionDays shouldBe 3
            takeout.staleMinutes shouldBe 60
        }
    }
