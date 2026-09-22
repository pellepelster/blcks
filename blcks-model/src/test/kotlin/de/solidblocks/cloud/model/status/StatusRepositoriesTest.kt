package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.AnyEntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.tenants.TenantStatus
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
            val id = AnyEntityId(UUID.randomUUID())

            healthRepository.latest(id).shouldBeNull()

            healthRepository.updateStatus(id, HealthStatus.unhealthy)
            healthRepository.updateStatus(id, HealthStatus.healthy)

            healthRepository.latest(id)?.status shouldBe HealthStatus.healthy
        }

        @Test
        fun `health list returns most recent first and honours the limit even when timestamps tie`() {
            val id = AnyEntityId(UUID.randomUUID())

            // Written in the same tick; the UUIDv7 id tie-breaks by insertion order.
            healthRepository.updateStatus(id, HealthStatus.unknown)
            healthRepository.updateStatus(id, HealthStatus.unhealthy)
            healthRepository.updateStatus(id, HealthStatus.healthy)

            healthRepository.list(id, 3).map { it.status } shouldBe
                listOf(HealthStatus.healthy, HealthStatus.unhealthy, HealthStatus.unknown)
            healthRepository.list(id, 1).map { it.status } shouldBe listOf(HealthStatus.healthy)
        }

        @Test
        fun `wasEverHealthy stays true once an entity was healthy, whatever came after`() {
            val id = AnyEntityId(UUID.randomUUID())

            healthRepository.wasEverHealthy(id) shouldBe false

            healthRepository.updateStatus(id, HealthStatus.unhealthy)
            healthRepository.wasEverHealthy(id) shouldBe false

            healthRepository.updateStatus(id, HealthStatus.healthy)
            healthRepository.wasEverHealthy(id) shouldBe true

            healthRepository.updateStatus(id, HealthStatus.unhealthy)
            healthRepository.wasEverHealthy(id) shouldBe true
        }

        @Test
        fun `wasEverHealthy only looks at the entity it was asked about`() {
            val healthy = AnyEntityId(UUID.randomUUID())
            val other = AnyEntityId(UUID.randomUUID())

            healthRepository.updateStatus(healthy, HealthStatus.healthy)

            healthRepository.wasEverHealthy(other) shouldBe false
        }

        @Test
        fun `latest status returns the most recently written status as its stored name`() {
            val id = AnyEntityId(UUID.randomUUID())

            statusRepository.latest(id.uuid).shouldBeNull()

            statusRepository.updateStatus(id, ServiceStatus.error)
            statusRepository.updateStatus(id, ServiceStatus.idle)

            statusRepository.latest(id.uuid).let {
                it?.status shouldBe ServiceStatus.idle.name
                it?.entity shouldBe id.uuid
            }
        }

        @Test
        fun `the table holds every entity's own vocabulary side by side`() {
            val service = AnyEntityId(UUID.randomUUID())
            val tenant = AnyEntityId(UUID.randomUUID())

            statusRepository.updateStatus(service, ServiceStatus.idle)
            statusRepository.updateStatus(tenant, TenantStatus.pending)

            statusRepository.latest(service.uuid)?.status shouldBe "idle"
            statusRepository.latest(tenant.uuid)?.status shouldBe "pending"
        }

        @Test
        fun `latest status honours the condition filter`() {
            val id = AnyEntityId(UUID.randomUUID())
            statusRepository.updateStatus(id, ServiceStatus.error)
            statusRepository.updateStatus(id, ServiceStatus.idle)

            statusRepository.latest(id.uuid, ENTITY_STATUS.STATUS.eq(ServiceStatus.error.name))?.status shouldBe
                ServiceStatus.error.name
            statusRepository.latest(id.uuid, ENTITY_STATUS.STATUS.eq(ServiceStatus.unknown.name)).shouldBeNull()
        }

        @Test
        fun `wasEver stays true once an entity recorded a status, whatever came after`() {
            val id = AnyEntityId(UUID.randomUUID())

            statusRepository.wasEver(id, ServiceStatus.idle) shouldBe false

            statusRepository.updateStatus(id, ServiceStatus.error)
            statusRepository.wasEver(id, ServiceStatus.idle) shouldBe false

            statusRepository.updateStatus(id, ServiceStatus.idle)
            statusRepository.wasEver(id, ServiceStatus.idle) shouldBe true

            // the gate is the timeline, not the status now: a value that came and went stays true
            statusRepository.updateStatus(id, ServiceStatus.error)
            statusRepository.wasEver(id, ServiceStatus.idle) shouldBe true
        }

        @Test
        fun `wasEver answers for the entity that recorded the status only`() {
            val id = AnyEntityId(UUID.randomUUID())
            val other = AnyEntityId(UUID.randomUUID())

            statusRepository.updateStatus(id, ServiceStatus.idle)

            statusRepository.wasEver(other, ServiceStatus.idle) shouldBe false
        }

        @Test
        fun `latest of many healths answers the newest row of each entity that has one`() {
            val a = AnyEntityId(UUID.randomUUID())
            val b = AnyEntityId(UUID.randomUUID())
            val silent = AnyEntityId(UUID.randomUUID())

            healthRepository.updateStatus(a, HealthStatus.healthy)
            healthRepository.updateStatus(a, HealthStatus.unhealthy)
            healthRepository.updateStatus(b, HealthStatus.healthy)

            val latest = healthRepository.latest(listOf(a.uuid, b.uuid, silent.uuid))

            latest.keys shouldBe setOf(a.uuid, b.uuid)
            latest[a.uuid]?.status shouldBe HealthStatus.unhealthy
            latest[b.uuid]?.status shouldBe HealthStatus.healthy
            healthRepository.latest(emptyList()) shouldBe emptyMap()
        }

        @Test
        fun `latest of many healths breaks a timestamp tie the way latest of one does`() {
            val id = AnyEntityId(UUID.randomUUID())

            // Written in the same tick; the UUIDv7 id tie-breaks by insertion order.
            healthRepository.updateStatus(id, HealthStatus.unknown)
            healthRepository.updateStatus(id, HealthStatus.unhealthy)
            healthRepository.updateStatus(id, HealthStatus.healthy)

            healthRepository.latest(listOf(id.uuid))[id.uuid] shouldBe healthRepository.latest(id)
        }

        @Test
        fun `latest of many statuses answers the newest stored name of each entity`() {
            val service = AnyEntityId(UUID.randomUUID())
            val tenant = AnyEntityId(UUID.randomUUID())

            statusRepository.updateStatus(service, ServiceStatus.error)
            statusRepository.updateStatus(service, ServiceStatus.idle)
            statusRepository.updateStatus(tenant, TenantStatus.pending)

            val latest = statusRepository.latest(listOf(service.uuid, tenant.uuid, UUID.randomUUID()))

            latest.mapValues { it.value.status } shouldBe mapOf(service.uuid to "idle", tenant.uuid to "pending")
            latest[service.uuid] shouldBe statusRepository.latest(service.uuid)
        }
    }
