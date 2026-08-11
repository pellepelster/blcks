package de.solidblocks.base

import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test

class SolidblocksBaseConfigurationTest {
    @Test
    fun `a production instance rejects the insecure default active key`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(prod = true)
        }
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(
                prod = true,
                secretKeys = mapOf(1 to "a-real-production-secret", 2 to INSECURE_DEFAULT_SECRET_KEY),
            )
        }
    }

    @Test
    fun `a production instance accepts a non-default active key even when an older version holds the default`() {
        shouldNotThrowAny {
            SolidblocksBaseConfiguration(
                prod = true,
                secretKeys = mapOf(1 to INSECURE_DEFAULT_SECRET_KEY, 2 to "a-real-production-secret"),
            )
        }
    }

    @Test
    fun `a non-production instance tolerates the default secret key`() {
        shouldNotThrowAny {
            SolidblocksBaseConfiguration(prod = false)
        }
    }

    @Test
    fun `secret keys must be non-empty, non-blank and versioned from 1`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(secretKeys = emptyMap())
        }
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(secretKeys = mapOf(0 to "a-key"))
        }
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(secretKeys = mapOf(1 to " "))
        }
    }

    @Test
    fun `the active key is the one with the highest version`() {
        val configuration =
            SolidblocksBaseConfiguration(secretKeys = mapOf(1 to "old-key", 2 to "new-key"))

        configuration.activeKeyVersion shouldBe 2
        configuration.activeKey shouldBe "new-key"
    }

    @Test
    fun `the failed health check interval defaults to a faster cadence than the healthy one`() {
        val configuration = SolidblocksBaseConfiguration()

        configuration.healthCheckFailedInterval shouldBeLessThan configuration.healthCheckInterval
        configuration.healthCheckFailedInterval shouldBeGreaterThan 0
    }

    @Test
    fun `effective ip addresses are the configured addresses, trimmed and without blanks`() {
        val configuration =
            SolidblocksBaseConfiguration(
                ipAddressesV4 = listOf(" 192.0.2.1 ", "", "192.0.2.2"),
                ipAddressesV6 = listOf(" 2001:db8::1 ", ""),
            )

        configuration.effectiveIpAddressesV4 shouldBe listOf("192.0.2.1", "192.0.2.2")
        configuration.effectiveIpAddressesV6 shouldBe listOf("2001:db8::1")
    }

    @Test
    fun `effective ipv4 addresses fall back to the primary interface address when none are configured`() {
        val configuration = SolidblocksBaseConfiguration()

        configuration.effectiveIpAddressesV4 shouldHaveSize 1
        configuration.effectiveIpAddressesV4.single().shouldNotBeBlank()
    }

    @Test
    fun `effective ipv6 addresses stay empty when none are configured`() {
        SolidblocksBaseConfiguration().effectiveIpAddressesV6.shouldBeEmpty()
    }

    @Test
    fun `keyForVersion resolves configured keys and rejects unknown versions`() {
        val configuration =
            SolidblocksBaseConfiguration(secretKeys = mapOf(1 to "old-key", 2 to "new-key"))

        configuration.keyForVersion(1) shouldBe "old-key"
        shouldThrow<IllegalStateException> {
            configuration.keyForVersion(3)
        }.message shouldContain "3"
    }
}
