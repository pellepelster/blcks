package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class JobConfigurationTest {
    @Test
    fun `the failed health check interval defaults to a faster cadence than the healthy one`() {
        val configuration = JobConfiguration()

        configuration.healthCheckFailedInterval shouldBeLessThan configuration.healthCheckInterval
    }

    @Test
    fun `an entity type leaves an unconfigured interval at the shared default`() {
        val configurations =
            listOf(
                SolidblocksTenantsConfiguration(),
                SolidblocksEnvironmentsConfiguration(),
                SolidblocksServersConfiguration(),
                SolidblocksDeploymentsConfiguration(),
                SolidblocksDomainsConfiguration(),
                SolidblocksServicesConfiguration(),
            )

        configurations.forEach {
            it.diffCheckInterval shouldBe JobConfiguration.DEFAULT_DIFF_CHECK_INTERVAL
            it.healthCheckInterval shouldBe JobConfiguration.DEFAULT_HEALTH_CHECK_INTERVAL
            it.healthCheckFailedInterval shouldBe JobConfiguration.DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
        }
    }

    @Test
    fun `a configured interval overrides the shared default`() {
        val configuration = SolidblocksTenantsConfiguration(diffCheckInterval = 5)

        configuration.diffCheckInterval shouldBe 5
        configuration.healthCheckInterval shouldBe JobConfiguration.DEFAULT_HEALTH_CHECK_INTERVAL
    }

    @Test
    fun `intervals must be positive`() {
        shouldThrow<IllegalArgumentException> {
            JobConfiguration(diffCheckInterval = 0)
        }
        shouldThrow<IllegalArgumentException> {
            JobConfiguration(healthCheckInterval = -1)
        }
        shouldThrow<IllegalArgumentException> {
            JobConfiguration(healthCheckFailedInterval = 0)
        }
    }

    @Test
    fun `a server is checked for maintenance every 12 hours unless configured otherwise`() {
        SolidblocksServersConfiguration().maintenanceCheckInterval shouldBe 43_200
        SolidblocksServersConfiguration(maintenanceCheckInterval = 60).maintenanceCheckInterval shouldBe 60
    }

    @Test
    fun `the maintenance check interval must be positive`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksServersConfiguration(maintenanceCheckInterval = 0)
        }.message shouldContain "solidblocks.servers.maintenance-check-interval"
    }

    @Test
    fun `a rejection names the entity type's own configuration key`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksTenantsConfiguration(diffCheckInterval = 0)
        }.message shouldContain "solidblocks.tenants.diff-check-interval"

        shouldThrow<IllegalArgumentException> {
            SolidblocksServersConfiguration(healthCheckInterval = 0)
        }.message shouldContain "solidblocks.servers.health-check-interval"
    }
}
