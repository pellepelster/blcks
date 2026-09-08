package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test

class SolidblocksAddressesConfigurationTest {
    @Test
    fun `effective ip addresses are the configured addresses, trimmed and without blanks`() {
        val configuration =
            SolidblocksAddressesConfiguration(
                ipAddressesV4 = listOf(" 192.0.2.1 ", "", "192.0.2.2"),
                ipAddressesV6 = listOf(" 2001:db8::1 ", ""),
            )

        configuration.effectiveIpAddressesV4 shouldBe listOf("192.0.2.1", "192.0.2.2")
        configuration.effectiveIpAddressesV6 shouldBe listOf("2001:db8::1")
    }

    @Test
    fun `effective ipv4 addresses fall back to the primary interface address when none are configured`() {
        val configuration = SolidblocksAddressesConfiguration()

        configuration.effectiveIpAddressesV4 shouldHaveSize 1
        configuration.effectiveIpAddressesV4.single().shouldNotBeBlank()
    }

    @Test
    fun `effective ipv6 addresses stay empty when none are configured`() {
        SolidblocksAddressesConfiguration().effectiveIpAddressesV6.shouldBeEmpty()
    }

    @Test
    fun `the base address must be a host, without a scheme or a path`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksAddressesConfiguration(baseAddress = " ")
        }.message shouldContain "solidblocks.addresses.base-address"

        shouldThrow<IllegalArgumentException> {
            SolidblocksAddressesConfiguration(baseAddress = "https://api.example.com")
        }.message shouldContain "solidblocks.addresses.base-address"

        shouldThrow<IllegalArgumentException> {
            SolidblocksAddressesConfiguration(baseAddress = "api.example.com/api/v1")
        }.message shouldContain "solidblocks.addresses.base-address"
    }

    @Test
    fun `a host with a port is a base address`() {
        SolidblocksAddressesConfiguration(baseAddress = "192.168.122.1:41234").baseAddress shouldBe
            "192.168.122.1:41234"
    }

    @Test
    fun `the local address must be an absolute url`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksAddressesConfiguration(localAddress = " ")
        }.message shouldContain "solidblocks.addresses.local-address"

        shouldThrow<IllegalArgumentException> {
            SolidblocksAddressesConfiguration(localAddress = "/relative")
        }.message shouldContain "solidblocks.addresses.local-address"
    }
}
