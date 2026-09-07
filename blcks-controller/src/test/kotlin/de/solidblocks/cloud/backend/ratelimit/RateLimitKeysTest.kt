package de.solidblocks.cloud.backend.ratelimit

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

class RateLimitKeysTest {
    private val keys = RateLimitKeys()

    @Test
    fun `an address written in another way is the same address`() {
        keys.forEmail("Person@Example.Com") shouldBe keys.forEmail("  person@example.com ")
        keys.forEmail("person@example.com") shouldNotBe keys.forEmail("person@example.org")
    }

    @Test
    fun `a key carries nothing of what it was made from`() {
        keys.forEmail("person@example.com") shouldNotContain "person"
        keys.forAddress("198.51.100.7") shouldNotContain "198"
    }

    @Test
    fun `two processes agree about nothing`() {
        RateLimitKeys().forEmail("person@example.com") shouldNotBe RateLimitKeys().forEmail("person@example.com")
    }

    @Test
    fun `ipv4 counts per address`() {
        keys.forAddress("198.51.100.7") shouldBe keys.forAddress("198.51.100.7")
        keys.forAddress("198.51.100.7") shouldNotBe keys.forAddress("198.51.100.8")
    }

    @Test
    fun `ipv6 counts per prefix, so a client cannot walk its own 64`() {
        keys.forAddress("2001:db8:1:1::1") shouldBe keys.forAddress("2001:db8:1:1:ffff:ffff:ffff:ffff")
        keys.forAddress("2001:db8:1:1::1") shouldNotBe keys.forAddress("2001:db8:1:2::1")

        // the same address as the container reports it: in brackets, with a zone
        keys.forAddress("[2001:db8:1:1::1]") shouldBe keys.forAddress("2001:db8:1:1::1%eth0")
    }

    @Test
    fun `an address that is not one is still a key of its own`() {
        keys.forAddress("unknown") shouldBe keys.forAddress("unknown")
        keys.forAddress("unknown") shouldNotBe keys.forAddress("")
    }
}
