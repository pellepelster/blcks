package de.solidblocks.base

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SolidblocksApiAddressesTest {
    private fun apiAddresses(
        rootDomain: String = "blcks.local",
        sslDisable: Boolean = false,
        baseAddress: String? = null,
    ) = SolidblocksApiAddresses(
        SolidblocksBaseConfiguration(rootDomain = rootDomain, sslDisable = sslDisable),
        SolidblocksAddressesConfiguration(baseAddress = baseAddress),
    )

    @Test
    fun `the base address is the api of the root domain when none is configured`() {
        apiAddresses(rootDomain = "example.com").baseAddress shouldBe "api.example.com"
    }

    @Test
    fun `a configured base address is used as it is`() {
        apiAddresses(rootDomain = "example.com", baseAddress = "192.168.122.1:41234").baseAddress shouldBe
            "192.168.122.1:41234"
    }

    @Test
    fun `the scheme is https unless the environment serves plain http`() {
        apiAddresses(rootDomain = "example.com").apiUrl shouldBe "https://api.example.com"
        apiAddresses(rootDomain = "example.com", sslDisable = true).apiUrl shouldBe "http://api.example.com"
    }

    @Test
    fun `every url a machine is given hangs off the base address`() {
        val addresses =
            apiAddresses(rootDomain = "example.com", sslDisable = true, baseAddress = "api.example.com:8080")

        addresses.ansibleEventsUrl shouldBe "http://api.example.com:8080/api/v1/ansible/events"
        addresses.cycloneDxReportUrl shouldBe "http://api.example.com:8080/api/v1/syft/reports/cyclonedx"
        addresses.spdxReportUrl shouldBe "http://api.example.com:8080/api/v1/syft/reports/spdx"
    }

    /**
     * The local stack: the controller runs on the developer's machine, so the address it is
     * configured with names that machine and a libvirt vm handed it would post to itself.
     */
    @Test
    fun `a loopback base address becomes the address another machine reaches this one at`() {
        val addresses = apiAddresses(sslDisable = true, baseAddress = "localhost:8080")

        addresses.baseAddress shouldBe "${primaryIpAddress()}:8080"
        addresses.cycloneDxReportUrl shouldBe "http://${primaryIpAddress()}:8080/api/v1/syft/reports/cyclonedx"
    }

    /**
     * What a deployed environment gets without configuring anything but its root domain - the
     * value the loopback default used to replace, which left every machine reporting to itself.
     */
    @Test
    fun `a deployed environment reports to the api of its root domain`() {
        val addresses = apiAddresses(rootDomain = "blcks-test.de")

        addresses.ansibleEventsUrl shouldBe "https://api.blcks-test.de/api/v1/ansible/events"
        addresses.cycloneDxReportUrl shouldBe "https://api.blcks-test.de/api/v1/syft/reports/cyclonedx"
        addresses.spdxReportUrl shouldBe "https://api.blcks-test.de/api/v1/syft/reports/spdx"
    }
}
