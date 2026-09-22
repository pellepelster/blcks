package de.solidblocks.hetzner.cloud

import com.github.benmanes.caffeine.cache.AsyncCache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Ticker
import de.solidblocks.hetzner.cloud.resources.ActionResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.future.await
import kotlinx.coroutines.future.future
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/**
 * A read cache in front of the Hetzner Cloud API, split by resource family and keyed by the
 * request path with its query string.
 *
 * Hetzner allows 3600 requests per hour per token, and a controller that diffs every entity every
 * 30 seconds asks the same handful of paths again and again. An answer is kept for [ttl]; while
 * it is fresh, a read of the same path costs no request. Concurrent reads of one path share a
 * single request: Caffeine keeps one future per key, the first reader loads it, the others wait
 * on it.
 *
 * The family of a path is its first segment after `v1/`: `servers`, `volumes`, `zones`, ... Each
 * family is a Caffeine cache of its own, so a write drops one family and the families related to
 * it ([RELATED]) and leaves the rest: a server create changes the server's volumes and networks,
 * but not the server types, the ssh keys or the dns zones.
 *
 * What is kept is the decoded response, or `null` for a 404, so a lookup by name that found
 * nothing is as cheap as one that did. A failed request is never kept.
 *
 * Invariants:
 * - A write through the api ([invalidate]) drops the family of the written path and every family
 *   related to it. A path of an unknown family drops everything, so a new resource api is correct
 *   before it is added to [KNOWN].
 * - A finished action drops the families of the resources it names; an action that names none
 *   drops everything.
 * - An action poll bypasses the cache, because its status is what a wait loop is waiting for.
 * - The cache holds only what one token may read, so one instance serves one token
 *   (see [HetznerApiCaches]).
 *
 * A [ttl] of zero disables the cache: every read goes to the api. [ticker] is the clock of the
 * entries; tests pass one they control. [loadContext] is where loads run: [Dispatchers.IO], or
 * for a test with a controlled [ticker] its own event loop. Caffeine stamps an entry's write time
 * when its future completes; on the test thread that happens before the reader resumes and
 * moves the clock.
 */
class HetznerApiCache internal constructor(
    val ttl: Duration,
    private val ticker: Ticker,
    loadContext: CoroutineContext,
) {
    constructor(
        ttl: Duration = DEFAULT_TTL,
        ticker: Ticker = Ticker.systemTicker(),
    ) : this(ttl, ticker, Dispatchers.IO)

    /** Caffeine keeps no nulls, so a 404 is kept as this and unwrapped on the way out. */
    private object NotFound

    private val families = ConcurrentHashMap<String, AsyncCache<String, Any>>()

    /**
     * Loads run here, not in the reader's coroutine: a load is shared by every reader of its
     * path, and the cancellation of one of them must not fail it for the others.
     */
    private val loads = CoroutineScope(SupervisorJob() + loadContext)

    /**
     * Requests answered from a fresh entry, and requests that had to load, summed over the
     * families. For tests and diagnostics; with a zero ttl nothing is counted.
     */
    val stats: Pair<Long, Long>
        get() {
            val stats = families.values.map { it.synchronous().stats() }
            return stats.sumOf { it.hitCount() } to stats.sumOf { it.missCount() }
        }

    /**
     * The value for [path]: the cached one while it is fresh, else the result of [load], which is
     * kept for [ttl]. One load runs per path at a time; a reader that arrives during it gets its
     * result. An exception from [load] propagates to every reader and keeps nothing.
     */
    suspend fun get(
        path: String,
        load: suspend () -> Any?,
    ): Any? {
        if (ttl.isZero) {
            return load()
        }

        val cache = families.computeIfAbsent(family(path)) { newCache() }
        val future = cache.get(path) { _, _ -> loads.future { load() ?: NotFound } }
        val value =
            try {
                // a copy, so a cancelled reader cancels its own wait and not the shared load
                future.copy().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // caffeine drops a failed future from a completion callback of its own, which may
                // run after this reader resumed; dropping it here keeps the next read a load
                cache.asMap().remove(path, future)
                throw e
            }

        return value.takeUnless { it === NotFound }
    }

    /**
     * Drops the family of [path] and every family related to it. Called around every write. A
     * path of a family not in [KNOWN] drops everything.
     */
    fun invalidate(path: String) {
        val family = family(path)
        if (family !in KNOWN) {
            invalidateAll()
            return
        }

        invalidate(setOf(family) + RELATED.getOrDefault(family, emptySet()))
    }

    /**
     * Drops the families of [resources], the ones a finished action names, and the families
     * related to them. An empty list or a type that maps to no known family drops everything.
     */
    fun invalidate(resources: List<ActionResource>) {
        val families = resources.map { familyOf(it) }
        if (families.isEmpty() || families.any { it !in KNOWN }) {
            invalidateAll()
            return
        }

        invalidate(families.flatMapTo(mutableSetOf()) { setOf(it) + RELATED.getOrDefault(it, emptySet()) })
    }

    /** Drops every entry of every family. */
    fun invalidateAll() {
        families.values.forEach { it.synchronous().invalidateAll() }
    }

    private fun invalidate(families: Set<String>) {
        families.forEach { this.families[it]?.synchronous()?.invalidateAll() }
    }

    private fun newCache(): AsyncCache<String, Any> =
        Caffeine
            .newBuilder()
            .expireAfterWrite(ttl)
            .ticker(ticker)
            .recordStats()
            .buildAsync()

    companion object {
        /**
         * Long enough that the diff jobs, which fire every 30 seconds, meet a fresh entry more
         * often than not; short enough that a change made outside the controller shows within
         * one cycle after the next.
         */
        val DEFAULT_TTL: Duration = Duration.ofSeconds(60)

        /** The families the resource apis read, by their path segment. */
        val KNOWN: Set<String> =
            setOf(
                "servers",
                "volumes",
                "networks",
                "firewalls",
                "floating_ips",
                "primary_ips",
                "placement_groups",
                "load_balancers",
                "certificates",
                "ssh_keys",
                "images",
                "zones",
                "server_types",
                "locations",
                "datacenters",
                "isos",
                "pricing",
            )

        /**
         * Families whose resources embed each other, so a write to one can change what a read of
         * the other returns: a server lists its volumes and networks, a volume its server, a
         * network its servers and load balancers, a load balancer its certificates. The relation
         * is undirected; a write to either side drops both. The catalog families (server types,
         * locations, datacenters, isos, pricing), the ssh keys, the images and the dns zones
         * relate to nothing.
         */
        val RELATED: Map<String, Set<String>> =
            listOf(
                "servers" to "volumes",
                "servers" to "networks",
                "servers" to "firewalls",
                "servers" to "floating_ips",
                "servers" to "primary_ips",
                "servers" to "placement_groups",
                "servers" to "load_balancers",
                "networks" to "load_balancers",
                "load_balancers" to "certificates",
            ).flatMap { (a, b) -> listOf(a to b, b to a) }
                .groupBy({ it.first }, { it.second })
                .mapValues { it.value.toSet() }

        /** The family of a request path: the first segment after `v1/`, without a query string. */
        fun family(path: String): String = path.removePrefix("v1/").substringBefore('/').substringBefore('?')

        /**
         * The family an action resource belongs to. Hetzner names the type in the singular of the
         * path segment (`server`, `floating_ip`); a dns record set lives under its zone.
         */
        fun familyOf(resource: ActionResource): String =
            when (resource.type) {
                "rrset" -> "zones"
                else -> "${resource.type}s"
            }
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
