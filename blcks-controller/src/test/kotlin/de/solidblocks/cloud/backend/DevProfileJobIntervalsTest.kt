package de.solidblocks.cloud.backend

import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_DIFF_CHECK_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_INTERVAL
import de.solidblocks.base.SolidblocksTakeoutConfiguration
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.io.ClassPathResource

/**
 * The dev profile (application-dev.yml) runs each job at two times its default interval. The
 * profile must write the numbers out, because a configuration value has no arithmetic. Thus this
 * test reads them and compares them to the defaults: a changed default fails the test, and does
 * not leave the profile at a multiple that is not two.
 *
 * The keys are read as they are written, thus a mistyped key has no value and fails the test also.
 * A key that binds to nothing would leave the dev environment at the default cadence.
 */
class DevProfileJobIntervalsTest {
    private val properties =
        YamlPropertySourceLoader().load("application-dev", ClassPathResource("application-dev.yml")).first()

    private fun interval(key: String) = (properties.getProperty(key) ?: error("$key is not set in application-dev.yml")).toString().toInt()

    @Test
    fun `each entity type runs its jobs at two times the default interval`() {
        ENTITY_TYPES.forEach { type ->
            interval("solidblocks.$type.diff-check-interval") shouldBe 2 * DEFAULT_DIFF_CHECK_INTERVAL
            interval("solidblocks.$type.health-check-interval") shouldBe 2 * DEFAULT_HEALTH_CHECK_INTERVAL
            interval("solidblocks.$type.health-check-failed-interval") shouldBe 2 * DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
        }
    }

    @Test
    fun `the takeout job is tried again at two times the default interval`() {
        interval("solidblocks.takeout.interval") shouldBe 2 * SolidblocksTakeoutConfiguration().interval
    }

    companion object {
        /** Each entity type that configures its job cadences, that is, each `JobConfiguration`. */
        private val ENTITY_TYPES = listOf("tenants", "environments", "servers", "services", "deployments", "domains")
    }
}
