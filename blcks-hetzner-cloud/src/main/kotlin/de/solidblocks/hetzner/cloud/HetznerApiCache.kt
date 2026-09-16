package de.solidblocks.hetzner.cloud

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * A read cache in front of the Hetzner Cloud API, keyed by the request path with its query string.
 *
 * Hetzner allows 3600 requests per hour per token, and a controller that diffs every entity every
 * 30 seconds asks the same handful of paths again and again. An answer is kept for [ttl]; while
 * it is fresh, a read of the same path costs no request. Concurrent reads of one path share a
 * single request: the first one loads, the others wait on its lock and then read the entry.
 *
 * What is kept is the decoded response, or `null` for a 404, so a lookup by name that found
 * nothing is as cheap as one that did. A failed request is never kept.
 *
 * Invariants:
 * - A write through the api ([invalidate]) drops every entry, not only the family the write
 *   touched: creating a server changes its volumes, attaching to a network changes the server.
 * - An action poll bypasses the cache, because its status is what a wait loop is waiting for.
 * - The cache holds only what one token may read, so one instance serves one token
 *   (see [HetznerApiCaches]).
 *
 * A [ttl] of zero disables the cache: every read goes to the api.
 */
class HetznerApiCache(
    val ttl: Duration = DEFAULT_TTL,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private class Entry(
        val value: Any?,
        val expiresAtNanos: Long,
    )

    private val entries = ConcurrentHashMap<String, Entry>()
    private val loads = ConcurrentHashMap<String, Mutex>()
    private val hits = AtomicLong()
    private val misses = AtomicLong()

    /** Requests answered from a fresh entry, and requests that had to load. For tests and diagnostics. */
    val stats: Pair<Long, Long> get() = hits.get() to misses.get()

    /**
     * The value for [path]: the cached one while it is fresh, else the result of [load], which is
     * kept for [ttl]. One load runs per path at a time; a reader that arrives during it gets its
     * result. An exception from [load] propagates and keeps nothing.
     */
    suspend fun get(
        path: String,
        load: suspend () -> Any?,
    ): Any? {
        if (ttl.isZero) {
            misses.incrementAndGet()
            return load()
        }

        fresh(path)?.let {
            hits.incrementAndGet()
            return it.value
        }

        return loads.computeIfAbsent(path) { Mutex() }.withLock {
            fresh(path)?.let {
                hits.incrementAndGet()
                return@withLock it.value
            }

            misses.incrementAndGet()
            val value = load()
            entries[path] = Entry(value, nanoTime() + ttl.toNanos())
            evictExpired()
            value
        }
    }

    /** Drops every entry. Called around every write, and after an action finished. */
    fun invalidate() {
        entries.clear()
    }

    private fun fresh(path: String): Entry? {
        val entry = entries[path] ?: return null
        if (entry.expiresAtNanos - nanoTime() > 0) {
            return entry
        }

        entries.remove(path, entry)
        return null
    }

    /** Keeps the map from growing with paths of resources that no longer exist. */
    private fun evictExpired() {
        val now = nanoTime()
        entries.entries.removeIf { it.value.expiresAtNanos - now <= 0 }
    }

    companion object {
        /**
         * Long enough that the diff jobs, which fire every 30 seconds, meet a fresh entry more
         * often than not; short enough that a change made outside the controller shows within
         * one cycle after the next.
         */
        val DEFAULT_TTL: Duration = Duration.ofSeconds(60)
    }
}

/**
 * One [HetznerApiCache] per token for the lifetime of the process. The controller builds a
 * [HetznerApi] per run and closes it after; a cache owned by the instance would only collapse
 * the repeats inside one run, and the load that matters is the same reads every 30 seconds
 * across runs. Keyed by a digest of the token, so the token itself is held nowhere but in the
 * api's client.
 */
object HetznerApiCaches {
    private val caches = ConcurrentHashMap<String, HetznerApiCache>()

    fun forToken(hcloudToken: String): HetznerApiCache = caches.computeIfAbsent(digest(hcloudToken)) { HetznerApiCache() }

    private fun digest(token: String) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
