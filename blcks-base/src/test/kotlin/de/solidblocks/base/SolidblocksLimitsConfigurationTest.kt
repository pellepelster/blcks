package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class SolidblocksLimitsConfigurationTest {
    @Test
    fun `the defaults are the production numbers`() {
        val limits = SolidblocksLimitsConfiguration()

        limits.environmentsPerTenant shouldBe 1
        limits.serversPerEnvironment shouldBe 2
    }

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
