package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.model.status.HealthEntity
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * A health reading has no expiry of its own: the row is never wiped and nothing compares its age,
 * so a check that stopped running would leave its last answer standing for good. The conversion is
 * where that age is taken into account.
 */
class ServiceStatusResponseTest {
    private val staleAfter = Duration.ofMinutes(2)

    @Test
    fun `a reading from within the window is reported as it was read`() {
        val read = NOW.minus(Duration.ofSeconds(30))

        val response = deployment(HealthStatus.healthy, read).toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = true)

        response.health shouldBe HealthStatus.healthy.name
        response.healthTimestamp shouldBe read
    }

    /** Nobody is asking any more, so what was true then says nothing about now. */
    @Test
    fun `a reading older than the window is reported as unknown, and says when it was read`() {
        val read = NOW.minus(Duration.ofMinutes(10))

        val response = deployment(HealthStatus.healthy, read).toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = true)

        response.health shouldBe HealthStatus.unknown.name
        // kept, so the console can say how old the last answer was
        response.healthTimestamp shouldBe read
    }

    /** An unhealthy reading ages the same way: it is no more current than a healthy one. */
    @Test
    fun `an unhealthy reading also goes stale`() {
        val response =
            deployment(HealthStatus.unhealthy, NOW.minus(Duration.ofMinutes(10)))
                .toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = true)

        response.health shouldBe HealthStatus.unknown.name
    }

    /**
     * A deployment nothing ever checked carries the repository's default, stamped with the epoch.
     * That is "never read", not a reading from 1970, and it has no time to show.
     */
    @Test
    fun `a deployment nothing ever read a health for has no timestamp`() {
        val response =
            deployment(HealthStatus.unknown, Instant.EPOCH).toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = true)

        response.health shouldBe HealthStatus.unknown.name
        response.healthTimestamp.shouldBeNull()
    }

    /**
     * A type that cannot say whether what it deployed answers has no health check at all, so no
     * reading is ever taken. That is a different answer from a check that ran and could not tell,
     * and the response says so rather than leaving every console to work it out.
     */
    @Test
    fun `a type that takes no readings reports that instead of unknown`() {
        val response =
            deployment(HealthStatus.unknown, Instant.EPOCH)
                .toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = false)

        response.health shouldBe HEALTH_NOT_CHECKED
    }

    /** Even a reading that exists is not reported for a type that takes none; it cannot be current. */
    @Test
    fun `a type that takes no readings reports that whatever the store holds`() {
        val response =
            deployment(HealthStatus.healthy, NOW)
                .toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = false)

        response.health shouldBe HEALTH_NOT_CHECKED
    }

    @Test
    fun `the row names the deployment and the environment it is about`() {
        val response = deployment(HealthStatus.healthy, NOW).toEnvironmentStatusResponse(staleAfter, NOW, healthChecked = true)

        response.deployment shouldBe
            TestEntities.DEPLOYMENT.id.uuid
                .toString()
        response.environment.name shouldBe TestEntities.DEPLOYMENT.environment.name.name
        response.version shouldBe TestEntities.DEPLOYMENT.version
        response.status shouldBe TestEntities.DEPLOYMENT.status.status
        response.statusTone shouldBe TestEntities.DEPLOYMENT.status.status.tone
    }

    private fun deployment(
        health: HealthStatus,
        read: Instant,
    ) = TestEntities.DEPLOYMENT.copy(
        health = HealthEntity(TestEntities.DEPLOYMENT.health.id, TestEntities.DEPLOYMENT.health.entity, health, read),
    )

    companion object {
        private val NOW = Instant.parse("2026-09-01T12:00:00Z")
    }
}
