package de.solidblocks.cloud.model

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import org.junit.jupiter.api.Test

class SolidblocksBaseConfigurationTest {
    @Test
    fun `a production instance rejects the insecure default secret key`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(prod = true)
        }
        shouldThrow<IllegalArgumentException> {
            SolidblocksBaseConfiguration(prod = true, secretKey = "")
        }
    }

    @Test
    fun `a production instance accepts an explicit secret key`() {
        shouldNotThrowAny {
            SolidblocksBaseConfiguration(prod = true, secretKey = "a-real-production-secret")
        }
    }

    @Test
    fun `a non-production instance tolerates the default secret key`() {
        shouldNotThrowAny {
            SolidblocksBaseConfiguration(prod = false)
        }
    }
}
