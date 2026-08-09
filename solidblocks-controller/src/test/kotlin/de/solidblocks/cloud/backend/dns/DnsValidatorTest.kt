package de.solidblocks.cloud.backend.dns

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.UnknownHostException

class DnsValidatorTest {
    private fun resolvingTo(vararg addresses: String) = DnsValidator({ addresses.map { InetAddress.getByName(it) } })

    @Test
    fun `pointsTo is true when all resolved addresses are in the list`() {
        val validator = resolvingTo("192.0.2.1", "192.0.2.2")

        validator.pointsTo("example.com", listOf("192.0.2.1", "192.0.2.2", "192.0.2.3")) shouldBe true
    }

    @Test
    fun `pointsTo is false when the domain resolves to an address outside the list`() {
        val validator = resolvingTo("192.0.2.1", "198.51.100.1")

        validator.pointsTo("example.com", listOf("192.0.2.1")) shouldBe false
    }

    @Test
    fun `pointsTo is false when the domain does not resolve`() {
        val validator = DnsValidator({ throw UnknownHostException(it) })

        validator.pointsTo("does-not-exist.example.com", listOf("192.0.2.1")) shouldBe false
    }

    @Test
    fun `pointsTo is false when the domain resolves to no addresses`() {
        val validator = DnsValidator({ emptyList() })

        validator.pointsTo("example.com", listOf("192.0.2.1")) shouldBe false
    }

    @Test
    fun `pointsTo is false when no expected addresses are given`() {
        val validator = resolvingTo("192.0.2.1")

        validator.pointsTo("example.com", emptyList()) shouldBe false
        validator.pointsTo("example.com", listOf(" ")) shouldBe false
    }

    @Test
    fun `pointsTo tolerates whitespace around expected addresses`() {
        val validator = resolvingTo("192.0.2.1")

        validator.pointsTo("example.com", listOf(" 192.0.2.1 ")) shouldBe true
    }
}
