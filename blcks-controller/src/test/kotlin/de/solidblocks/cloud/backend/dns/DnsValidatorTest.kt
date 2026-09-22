package de.solidblocks.cloud.backend.dns

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.UnknownHostException

class DnsValidatorTest {
    private fun resolvingTo(vararg addresses: String) = DnsValidator({ addresses.map { InetAddress.getByName(it) } })

    private val v4 = listOf("192.0.2.1")
    private val v6 = listOf("2001:db8::1")

    @Test
    fun `pointsTo is true when all resolved addresses are in the lists`() {
        val validator = resolvingTo("192.0.2.1", "2001:db8::1")

        validator.pointsTo("example.com", listOf("192.0.2.1", "192.0.2.2"), v6) shouldBe true
    }

    @Test
    fun `pointsTo is false when the domain resolves to an address outside the lists`() {
        val validator = resolvingTo("192.0.2.1", "198.51.100.1")

        validator.pointsTo("example.com", v4, emptyList()) shouldBe false
    }

    @Test
    fun `pointsTo is false when the domain does not resolve`() {
        val validator = DnsValidator({ throw UnknownHostException(it) })

        validator.pointsTo("does-not-exist.example.com", v4, v6) shouldBe false
    }

    @Test
    fun `pointsTo is false when the domain resolves to no addresses`() {
        val validator = DnsValidator({ emptyList() })

        validator.pointsTo("example.com", v4, emptyList()) shouldBe false
    }

    /**
     * A name that does not exist is an answer: it points nowhere. A resolver that could not answer
     * says nothing at all, and a caller that acts on it over and over has to tell the two apart.
     */
    @Test
    fun `pointsToOrNull is null when the lookup could not be answered, false when the name does not resolve`() {
        val failing = DnsValidator({ throw DnsLookupException("no resolver") })
        val missing = DnsValidator({ throw UnknownHostException(it) })

        failing.pointsToOrNull("example.com", v4, v6) shouldBe null
        missing.pointsToOrNull("does-not-exist.example.com", v4, v6) shouldBe false
    }

    /** The plain answer keeps its meaning: a lookup that could not be answered is not a pass. */
    @Test
    fun `pointsTo is false when the lookup could not be answered`() {
        val failing = DnsValidator({ throw DnsLookupException("no resolver") })

        failing.pointsTo("example.com", v4, v6) shouldBe false
    }

    /** The tab asks whether the records are there yet, so a failed lookup reads as missing. */
    @Test
    fun `check reports everything missing when the lookup could not be answered`() {
        val failing = DnsValidator({ throw DnsLookupException("no resolver") })

        failing.check("example.com", v4, v6).map { it.status } shouldContainExactly
            listOf(DnsCheckStatus.MISSING, DnsCheckStatus.MISSING)
    }

    @Test
    fun `pointsTo is false when no expected addresses are given`() {
        val validator = resolvingTo("192.0.2.1")

        validator.pointsTo("example.com", emptyList(), emptyList()) shouldBe false
        validator.pointsTo("example.com", listOf(" "), emptyList()) shouldBe false
    }

    @Test
    fun `pointsTo tolerates whitespace around expected addresses`() {
        val validator = resolvingTo("192.0.2.1")

        validator.pointsTo("example.com", listOf(" 192.0.2.1 "), emptyList()) shouldBe true
    }

    @Test
    fun `check reports one entry per expected address, A for ipv4 and AAAA for ipv6`() {
        val validator = resolvingTo("192.0.2.1", "2001:db8::1")

        val checks = validator.check("example.com", v4, v6)

        checks shouldContainExactly
            listOf(
                DnsRecordCheck(DnsRecordType.A, "example.com", "192.0.2.1", DnsCheckStatus.OK, listOf("192.0.2.1")),
                DnsRecordCheck(
                    DnsRecordType.AAAA,
                    "example.com",
                    "2001:db8::1",
                    DnsCheckStatus.OK,
                    listOf("2001:db8:0:0:0:0:0:1"),
                ),
            )
    }

    private fun publishing(vararg strings: String) = DnsValidator({ emptyList() }, { strings.toList() })

    @Test
    fun `checkTxt is OK when one of the strings is the expected value`() {
        val validator = publishing("v=spf1 -all", " blcks-verification=abc ")

        validator.checkTxt("_blcks-verification.example.com", "blcks-verification=abc") shouldBe
            DnsRecordCheck(
                DnsRecordType.TXT,
                "_blcks-verification.example.com",
                "blcks-verification=abc",
                DnsCheckStatus.OK,
                listOf("v=spf1 -all", "blcks-verification=abc"),
            )
        validator.hasTxt("_blcks-verification.example.com", "blcks-verification=abc") shouldBe true
    }

    @Test
    fun `checkTxt is a mismatch for a string that only contains the value`() {
        val validator = publishing("blcks-verification=abcd", "xblcks-verification=abc")

        validator.checkTxt("_blcks-verification.example.com", "blcks-verification=abc").status shouldBe
            DnsCheckStatus.MISMATCH
        validator.hasTxt("_blcks-verification.example.com", "blcks-verification=abc") shouldBe false
    }

    @Test
    fun `checkTxt is missing when the name has no strings, or cannot be read`() {
        publishing().checkTxt("_blcks-verification.example.com", "blcks-verification=abc").status shouldBe
            DnsCheckStatus.MISSING

        val failing = DnsValidator({ emptyList() }, { throw DnsLookupException("no resolver") })
        failing.checkTxt("_blcks-verification.example.com", "blcks-verification=abc").status shouldBe
            DnsCheckStatus.MISSING
    }

    @Test
    fun `check compares ipv6 addresses by value, not by notation`() {
        val validator = resolvingTo("2001:0db8:0000:0000:0000:0000:0000:0001")

        validator.check("example.com", emptyList(), v6).single().status shouldBe DnsCheckStatus.OK
    }

    @Test
    fun `check reports a missing AAAA record while the A record is fine`() {
        val validator = resolvingTo("192.0.2.1")

        val checks = validator.check("example.com", v4, v6)

        checks.map { it.status } shouldContainExactly listOf(DnsCheckStatus.OK, DnsCheckStatus.MISSING)
        checks.last().actualValues.shouldBeEmpty()
    }

    @Test
    fun `check reports a mismatch with the found addresses of that record type`() {
        val validator = resolvingTo("198.51.100.1", "2001:db8::1")

        val checks = validator.check("example.com", v4, v6)

        checks.first() shouldBe
            DnsRecordCheck(DnsRecordType.A, "example.com", "192.0.2.1", DnsCheckStatus.MISMATCH, listOf("198.51.100.1"))
        // the AAAA record is untouched by the wrong A record
        checks.last().status shouldBe DnsCheckStatus.OK
    }

    @Test
    fun `check reports everything missing when the domain does not resolve`() {
        val validator = DnsValidator({ throw UnknownHostException(it) })

        validator.check("does-not-exist.example.com", v4, v6).map { it.status } shouldContainExactly
            listOf(DnsCheckStatus.MISSING, DnsCheckStatus.MISSING)
    }

    @Test
    fun `check reports no entries for a record type without expected addresses`() {
        val validator = resolvingTo("192.0.2.1")

        validator.check("example.com", v4, emptyList()).map { it.type } shouldContainExactly listOf(DnsRecordType.A)
    }

    @Test
    fun `check reports a mismatch for an expected value that is not an ip address`() {
        val validator = resolvingTo("192.0.2.1")

        validator.check("example.com", listOf("not-an-ip"), emptyList()).single().status shouldBe
            DnsCheckStatus.MISMATCH
    }
}
