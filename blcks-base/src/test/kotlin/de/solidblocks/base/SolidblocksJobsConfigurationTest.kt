package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class SolidblocksJobsConfigurationTest {
    private val configuration = SolidblocksJobsConfiguration()

    @Test
    fun `the lock duration must be positive`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksJobsConfiguration(lockDuration = Duration.ZERO)
        }.message shouldContain "solidblocks.jobs.lock-duration"

        shouldThrow<IllegalArgumentException> {
            SolidblocksJobsConfiguration(lockDuration = Duration.ofSeconds(-1))
        }
    }

    @Test
    fun `the jitter factor must be a fraction of an interval`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksJobsConfiguration(jitterFactor = -0.1)
        }.message shouldContain "solidblocks.jobs.jitter-factor"

        shouldThrow<IllegalArgumentException> {
            SolidblocksJobsConfiguration(jitterFactor = 1.1)
        }
    }

    @Test
    fun `an offset stays inside the configured part of the interval`() {
        repeat(1000) {
            val offset = configuration.jitterMillis(UUID.randomUUID().toString(), intervalSeconds = 30)

            offset shouldBeGreaterThanOrEqual 0
            offset shouldBeLessThan (30 * 1000 * SolidblocksJobsConfiguration.DEFAULT_JITTER_FACTOR).toLong()
        }
    }

    @Test
    fun `the same seed answers the same offset`() {
        val seed = UUID.randomUUID().toString()

        configuration.jitterMillis(seed, intervalSeconds = 30) shouldBe configuration.jitterMillis(seed, intervalSeconds = 30)
    }

    @Test
    fun `the jobs of one entity are given offsets of their own`() {
        val entity = UUID.randomUUID()

        val offsets =
            listOf("ServerDiffJob", "ServerHealthCheckJob", "ServerDestroyJob").map {
                configuration.jitterMillis("$entity-$it", intervalSeconds = 30)
            }

        offsets.toSet() shouldHaveSize offsets.size
    }

    @Test
    fun `the entities of one type are spread over the window`() {
        val offsets =
            (0 until 100).map {
                configuration.jitterMillis("${UUID.randomUUID()}-ServerDiffJob", intervalSeconds = 30)
            }

        // A handful of collisions is expected out of a 7500 millisecond window; a constant offset,
        // which is what the herd this guards against looks like, is not.
        offsets.toSet().size.toLong() shouldBeGreaterThanOrEqual 90L
    }

    @Test
    fun `a zero factor switches the jitter off`() {
        val off = SolidblocksJobsConfiguration(jitterFactor = 0.0)

        off.jitterMillis(UUID.randomUUID().toString(), intervalSeconds = 30) shouldBe 0
    }

    @Test
    fun `an interval too short for the window gets no offset rather than a rounded one`() {
        val off = SolidblocksJobsConfiguration(jitterFactor = 0.001)

        off.jitterMillis(UUID.randomUUID().toString(), intervalSeconds = 1) shouldBe 0
    }
}
