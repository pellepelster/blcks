package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class SolidblocksLimitsConfigurationTest {
    /** The production ceilings, which a deployed production environment gets by setting nothing. */
    @Test
    fun `the defaults are the production numbers`() {
        val limits = SolidblocksLimitsConfiguration()

        limits.environmentsPerTenant shouldBe 1
        limits.serversPerEnvironment shouldBe 2
    }

    /**
     * A ceiling of zero is a misconfiguration rather than a setting: registration gives every
     * tenant a default environment, so no tenant could register, and no service could be deployed.
     * Refused where it is read, which is the context starting, rather than at the create it would
     * turn away.
     */
    @Test
    fun `a limit below one is refused`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksLimitsConfiguration(environmentsPerTenant = 0)
        }.message.shouldContain("solidblocks.limits.environments-per-tenant")

        shouldThrow<IllegalArgumentException> {
            SolidblocksLimitsConfiguration(serversPerEnvironment = 0)
        }.message.shouldContain("solidblocks.limits.servers-per-environment")
    }
}
