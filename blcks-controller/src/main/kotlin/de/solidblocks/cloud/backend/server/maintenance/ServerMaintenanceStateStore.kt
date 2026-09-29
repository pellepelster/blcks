package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.entities.ServerId
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** The last maintenance check of a server, and when it was made. */
data class ServerMaintenanceState(
    val result: ServerMaintenanceResult,
    val checkedAt: Instant,
)

/**
 * The newest [ServerMaintenanceState] of each server, in memory only.
 *
 * A restart of the controller empties it, and [ServerMaintenanceCheckJob] fills it again on the first
 * run after the start. No cache with expiry or size limit: the runs are 12 hours apart, and an
 * entry that expired before the next run would read as "not checked". One entry per server keeps
 * the map small.
 */
@Component
class ServerMaintenanceStateStore {
    private val states = ConcurrentHashMap<ServerId, ServerMaintenanceState>()

    /** The newest check of [server], or null where the server was not checked since the start. */
    fun get(server: ServerId): ServerMaintenanceState? = states[server]

    /** Replaces what is kept for [server] with [result]. */
    fun record(
        server: ServerId,
        result: ServerMaintenanceResult,
        checkedAt: Instant = Instant.now(),
    ) {
        states[server] = ServerMaintenanceState(result, checkedAt)
    }

    /** Forgets [server], for a server that is destroyed. */
    fun remove(server: ServerId) {
        states.remove(server)
    }
}
