package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class StatusRepositoriesTest
    @Autowired
    constructor(
        private val healthRepository: EntityHealthRepository,
        private val statusRepository: EntityStatusRepository,
    ) {
        @Test
        fun `latest health returns the most recently written status`() {
            val id = EntityId(UUID.randomUUID())

            healthRepository.latest(id).shouldBeNull()

            healthRepository.updateStatus(id, EntityHealthStatus.unhealthy)
            healthRepository.updateStatus(id, EntityHealthStatus.healthy)

            healthRepository.latest(id)?.status shouldBe EntityHealthStatus.healthy
        }

        @Test
        fun `health list returns most recent first and honours the limit even when timestamps tie`() {
            val id = EntityId(UUID.randomUUID())

            // Written in the same tick; the UUIDv7 id tie-breaks by insertion order.
            healthRepository.updateStatus(id, EntityHealthStatus.unknown)
            healthRepository.updateStatus(id, EntityHealthStatus.unhealthy)
            healthRepository.updateStatus(id, EntityHealthStatus.healthy)

            healthRepository.list(id, 3).map { it.status } shouldBe
                listOf(EntityHealthStatus.healthy, EntityHealthStatus.unhealthy, EntityHealthStatus.unknown)
            healthRepository.list(id, 1).map { it.status } shouldBe listOf(EntityHealthStatus.healthy)
        }

        @Test
        fun `latestWithDefault falls back to unknown for an entity without health`() {
            val id = UUID.randomUUID()

            healthRepository.latestWithDefault(id).let {
                it.status shouldBe EntityHealthStatus.unknown
                it.entity shouldBe id
            }
        }

        @Test
        fun `latest status returns the most recently written status`() {
            val id = EntityId(UUID.randomUUID())

            statusRepository.latest(id.uuid).shouldBeNull()

            statusRepository.updateStatus(id, EntityStatus.applyPending)
            statusRepository.updateStatus(id, EntityStatus.ok)

            statusRepository.latest(id.uuid).let {
                it?.status shouldBe EntityStatus.ok
                it?.entity shouldBe id.uuid
            }
        }

        @Test
        fun `latest status honours the condition filter`() {
            val id = EntityId(UUID.randomUUID())
            statusRepository.updateStatus(id, EntityStatus.applyRunning)
            statusRepository.updateStatus(id, EntityStatus.ok)

            statusRepository.latest(id.uuid, ENTITY_STATUS.STATUS.eq(EntityStatus.applyRunning.name))?.status shouldBe
                EntityStatus.applyRunning
            statusRepository.latest(id.uuid, ENTITY_STATUS.STATUS.eq(EntityStatus.error.name)).shouldBeNull()
        }

        @Test
        fun `cleanupEphemeralData removes all health and status rows`() {
            val id = EntityId(UUID.randomUUID())
            healthRepository.updateStatus(id, EntityHealthStatus.healthy)
            statusRepository.updateStatus(id, EntityStatus.ok)

            healthRepository.cleanupEphemeralData()
            statusRepository.cleanupEphemeralData()

            healthRepository.latest(id).shouldBeNull()
            statusRepository.latest(id.uuid).shouldBeNull()
        }
    }
