package de.solidblocks.cloud.backend

import de.solidblocks.base.JobConfiguration
import de.solidblocks.base.SolidblocksDeploymentsConfiguration
import de.solidblocks.base.SolidblocksDomainsConfiguration
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.SolidblocksTenantsConfiguration
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * Each entity type binds its own prefix, and a mistyped one would silently leave the type on the
 * defaults instead of failing - so this asserts the faster cadence `application-test.yml`
 * configures actually arrives, rather than comparing a type against its own bound value.
 */
@BackendServiceTest
@DisableJobs
class JobConfigurationBindingTest
    @Autowired
    constructor(
        private val tenants: SolidblocksTenantsConfiguration,
        private val environments: SolidblocksEnvironmentsConfiguration,
        private val servers: SolidblocksServersConfiguration,
        private val deployments: SolidblocksDeploymentsConfiguration,
        private val domains: SolidblocksDomainsConfiguration,
        private val services: SolidblocksServicesConfiguration,
    ) {
        @Test
        fun `every entity type binds the intervals configured under its own prefix`() {
            val configured = listOf(tenants, environments, servers, deployments, domains, services)

            configured.forEach {
                it.diffCheckInterval shouldBe TEST_INTERVAL
                it.healthCheckInterval shouldBe TEST_INTERVAL
            }
        }

        @Test
        fun `an interval left unconfigured keeps its default`() {
            tenants.healthCheckFailedInterval shouldBe JobConfiguration.DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
        }

        companion object {
            /** What `application-test.yml` sets every type to, well below the production defaults. */
            private const val TEST_INTERVAL = 5
        }
    }
