package de.solidblocks.base

import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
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
    fun `the root domain and every name below it are platform domains`() {
        val configuration = SolidblocksBaseConfiguration(rootDomain = "blcks.de")

        configuration.isPlatformDomain("blcks.de") shouldBe true
        configuration.isPlatformDomain("blog.acme.blcks.de") shouldBe true
        configuration.isPlatformDomain("shop.default.acme.blcks.de") shouldBe true
        configuration.isPlatformDomain("api.blcks.de") shouldBe true
        // domain names are case-insensitive, so the check is
        configuration.isPlatformDomain("Blog.Acme.BLCKS.DE") shouldBe true
    }

    @Test
    fun `a name that merely ends with the root domain's letters is not a platform domain`() {
        val configuration = SolidblocksBaseConfiguration(rootDomain = "blcks.de")

        configuration.isPlatformDomain("example.com") shouldBe false
        configuration.isPlatformDomain("notblcks.de") shouldBe false
        configuration.isPlatformDomain("blcks.de.example.com") shouldBe false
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
