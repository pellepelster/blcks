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

class HetznerApiCache internal constructor(
    val ttl: Duration,
    private val ticker: Ticker,
    loadContext: CoroutineContext,
) {
    constructor(
        ttl: Duration = DEFAULT_TTL,
        ticker: Ticker = Ticker.systemTicker(),
    ) : this(ttl, ticker, Dispatchers.IO)

    private object NotFound

    private val families = ConcurrentHashMap<String, AsyncCache<String, Any>>()

    private val loads = CoroutineScope(SupervisorJob() + loadContext)

    val stats: Pair<Long, Long>
        get() {
            val stats = families.values.map { it.synchronous().stats() }
            return stats.sumOf { it.hitCount() } to stats.sumOf { it.missCount() }
        }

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
                future.copy().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                cache.asMap().remove(path, future)
                throw e
            }

        return value.takeUnless { it === NotFound }
    }

    fun invalidate(path: String) {
        val family = family(path)
        if (family !in KNOWN) {
            invalidateAll()
            return
        }

        invalidate(setOf(family) + RELATED.getOrDefault(family, emptySet()))
    }

    fun invalidate(resources: List<ActionResource>) {
        val families = resources.map { familyOf(it) }
        if (families.isEmpty() || families.any { it !in KNOWN }) {
            invalidateAll()
            return
        }

        invalidate(families.flatMapTo(mutableSetOf()) { setOf(it) + RELATED.getOrDefault(it, emptySet()) })
    }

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
        val DEFAULT_TTL: Duration = Duration.ofSeconds(60)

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

        fun family(path: String): String = path.removePrefix("v1/").substringBefore('/').substringBefore('?')

        fun familyOf(resource: ActionResource): String =
            when (resource.type) {
                "rrset" -> "zones"
                else -> "${resource.type}s"
            }
    }
}

object HetznerApiCaches {
    private val caches = ConcurrentHashMap<String, HetznerApiCache>()

    fun forToken(hcloudToken: String): HetznerApiCache = caches.computeIfAbsent(digest(hcloudToken)) { HetznerApiCache() }

    private fun digest(token: String) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
