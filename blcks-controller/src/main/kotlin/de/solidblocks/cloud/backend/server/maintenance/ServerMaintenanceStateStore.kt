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

    /** When [ServerMaintenanceJob] last restarted a server; see [ServerMaintenanceInput.lastReboot]. */
    private val reboots = ConcurrentHashMap<ServerId, Instant>()

    /** Until when a server is being restarted, see [isRestarting]. */
    private val restarting = ConcurrentHashMap<ServerId, Instant>()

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

    /** When [ServerMaintenanceJob] last restarted [server]; null when it did not since the start. */
    fun lastReboot(server: ServerId): Instant? = reboots[server]

    /** Records that [server] is restarted at [at]. */
    fun recordReboot(
        server: ServerId,
        at: Instant = Instant.now(),
    ) {
        reboots[server] = at
    }

    /**
     * Marks [server] as being restarted until [until], so the health check does not report a
     * planned restart as an outage. The marker ends by itself at [until], so a restart that never
     * clears it does not hide the server from the health check for good.
     */
    fun markRestarting(
        server: ServerId,
        until: Instant,
    ) {
        restarting[server] = until
    }

    fun clearRestarting(server: ServerId) {
        restarting.remove(server)
    }

    /** Whether [server] is being restarted at [now]; see [markRestarting]. */
    fun isRestarting(
        server: ServerId,
        now: Instant = Instant.now(),
    ): Boolean = restarting[server]?.isAfter(now) == true

    /** Forgets [server], for a server that is destroyed. */
    fun remove(server: ServerId) {
        states.remove(server)
        reboots.remove(server)
        restarting.remove(server)
    }
}
