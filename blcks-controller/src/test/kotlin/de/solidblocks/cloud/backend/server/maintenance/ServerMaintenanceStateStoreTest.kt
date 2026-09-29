package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.entities.ServerId
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ServerMaintenanceStateStoreTest {
    private val store = ServerMaintenanceStateStore()
    private val server = ServerId(UUID.randomUUID())

    @Test
    fun `a server that was not checked has no state`() {
        store.get(server).shouldBeNull()
    }

    @Test
    fun `a new check replaces the one before`() {
        store.record(server, ServerMaintenanceResult.NotInstalled, Instant.parse("2026-09-29T06:00:00Z"))
        store.record(server, ServerMaintenanceResult.Failed("down"), Instant.parse("2026-09-29T18:00:00Z"))

        store.get(server) shouldBe
            ServerMaintenanceState(ServerMaintenanceResult.Failed("down"), Instant.parse("2026-09-29T18:00:00Z"))
    }

    @Test
    fun `a removed server has no state`() {
        store.record(server, ServerMaintenanceResult.NotInstalled)

        store.remove(server)

        store.get(server).shouldBeNull()
    }

    @Test
    fun `servers are kept apart`() {
        val other = ServerId(UUID.randomUUID())
        store.record(server, ServerMaintenanceResult.NotInstalled)

        store.get(other).shouldBeNull()
    }
}
