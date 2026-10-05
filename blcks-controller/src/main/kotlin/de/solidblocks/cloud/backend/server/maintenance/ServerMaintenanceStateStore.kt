package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.entities.ServerId
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class ServerMaintenanceState(
    val result: ServerMaintenanceResult,
    val checkedAt: Instant,
)

@Component
class ServerMaintenanceStateStore {
    private val states = ConcurrentHashMap<ServerId, ServerMaintenanceState>()

    private val reboots = ConcurrentHashMap<ServerId, Instant>()

    private val restarting = ConcurrentHashMap<ServerId, Instant>()

    fun get(server: ServerId): ServerMaintenanceState? = states[server]

    fun record(
        server: ServerId,
        result: ServerMaintenanceResult,
        checkedAt: Instant = Instant.now(),
    ) {
        states[server] = ServerMaintenanceState(result, checkedAt)
    }

    fun lastReboot(server: ServerId): Instant? = reboots[server]

    fun recordReboot(
        server: ServerId,
        at: Instant = Instant.now(),
    ) {
        reboots[server] = at
    }

    fun markRestarting(
        server: ServerId,
        until: Instant,
    ) {
        restarting[server] = until
    }

    fun clearRestarting(server: ServerId) {
        restarting.remove(server)
    }

    fun isRestarting(
        server: ServerId,
        now: Instant = Instant.now(),
    ): Boolean = restarting[server]?.isAfter(now) == true

    fun remove(server: ServerId) {
        states.remove(server)
        reboots.remove(server)
        restarting.remove(server)
    }
}
