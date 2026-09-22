package de.solidblocks.hetzner.cloud

import com.github.benmanes.caffeine.cache.Ticker
import de.solidblocks.hetzner.cloud.resources.ActionResponseWrapper
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import kotlin.coroutines.ContinuationInterceptor

class HetznerApiCacheTest {
    @Serializable
    data class Thing(
        val name: String,
    )

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val success = """{"action":{"command":"x","id":1,"progress":100,"resources":[],"started":"now","status":"success"}}"""

    private val serverActionDone =
        """{"action":{"command":"x","id":1,"progress":100,"resources":[{"id":1,"type":"server"}],"started":"now","status":"success"}}"""

    /** Answers every request with [body] and [status], counting the requests it saw. */
    private fun engine(
        body: String = """{"name":"a"}""",
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = MockEngine { respond(body, status, json) }

    private fun api(
        engine: MockEngine,
        cache: HetznerApiCache = HetznerApiCache(),
    ) = HetznerApi("token-${UUID.randomUUID()}", cache, engine)

    private fun MockEngine.gets(path: String) = requestHistory.count { it.method == HttpMethod.Get && it.url.encodedPath == "/$path" }

    @Test
    fun `a second read of the same path is answered without a request`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            assertEquals(Thing("a"), api.get<Thing>("v1/things/1"))
            assertEquals(Thing("a"), api.get<Thing>("v1/things/1"))

            assertEquals(1, engine.gets("v1/things/1"))
        }

    @Test
    fun `the query string is part of the key`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/things?name=a")
            api.get<Thing>("v1/things?name=b")

            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `a 404 is kept as null`() =
        runBlocking {
            val engine = engine(status = HttpStatusCode.NotFound)
            val api = api(engine)

            assertNull(api.get<Thing>("v1/things/1"))
            assertNull(api.get<Thing>("v1/things/1"))

            assertEquals(1, engine.gets("v1/things/1"))
        }

    @Test
    fun `a failed read keeps nothing`() =
        runBlocking {
            val engine = engine(status = HttpStatusCode.InternalServerError)
            val api = api(engine)

            assertThrows(RuntimeException::class.java) { runBlocking { api.get<Thing>("v1/things/1") } }
            assertThrows(RuntimeException::class.java) { runBlocking { api.get<Thing>("v1/things/1") } }

            assertEquals(2, engine.gets("v1/things/1"))
        }

    @Test
    fun `a write drops its family and the families related to it, and keeps the rest`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/volumes/2")
            api.get<Thing>("v1/server_types/3")
            api.get<Thing>("v1/zones/example.com")
            api.post<Thing>("v1/servers")
            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/volumes/2")
            api.get<Thing>("v1/server_types/3")
            api.get<Thing>("v1/zones/example.com")

            assertEquals(2, engine.gets("v1/servers/1"))
            assertEquals(2, engine.gets("v1/volumes/2"))
            assertEquals(1, engine.gets("v1/server_types/3"))
            assertEquals(1, engine.gets("v1/zones/example.com"))
        }

    @Test
    fun `a write to a related family drops the servers`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/servers/1")
            api.post<Thing>("v1/volumes/2/actions/attach")
            api.get<Thing>("v1/servers/1")

            assertEquals(2, engine.gets("v1/servers/1"))
        }

    @Test
    fun `a dns record write keeps the servers`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/zones/example.com/rrsets/www/A")
            api.post<Thing>("v1/zones/example.com/rrsets")
            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/zones/example.com/rrsets/www/A")

            assertEquals(1, engine.gets("v1/servers/1"))
            assertEquals(2, engine.gets("v1/zones/example.com/rrsets/www/A"))
        }

    @Test
    fun `a write to an unknown family drops everything`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/zones/example.com")
            api.post<Thing>("v1/things")
            api.get<Thing>("v1/servers/1")
            api.get<Thing>("v1/zones/example.com")

            assertEquals(2, engine.gets("v1/servers/1"))
            assertEquals(2, engine.gets("v1/zones/example.com"))
        }

    @Test
    fun `a delete drops its family`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/servers/1")
            api.delete("v1/servers/1")
            api.get<Thing>("v1/servers/1")

            assertEquals(2, engine.gets("v1/servers/1"))
        }

    @Test
    fun `the family of a path is its first segment`() {
        assertEquals("servers", HetznerApiCache.family("v1/servers?name=a&page=1"))
        assertEquals("servers", HetznerApiCache.family("v1/servers/1"))
        assertEquals("zones", HetznerApiCache.family("v1/zones/example.com/rrsets/www/A"))
        assertEquals("pricing", HetznerApiCache.family("v1/pricing"))
    }

    @Test
    fun `the relation between families is symmetric`() {
        HetznerApiCache.RELATED.forEach { (family, related) ->
            related.forEach { assertEquals(true, HetznerApiCache.RELATED[it]?.contains(family), "$it -> $family") }
        }
    }

    @Test
    fun `an uncached read always goes to the api`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/things/actions/1", cached = false)
            api.get<Thing>("v1/things/actions/1", cached = false)

            assertEquals(2, engine.gets("v1/things/actions/1"))
        }

    @Test
    fun `an action poll of a resource api is not cached`() =
        runBlocking {
            val engine = engine(body = success)
            val api = api(engine)

            api.servers.action(1)
            api.servers.action(1)

            assertEquals(2, engine.gets("v1/servers/actions/1"))
        }

    @Test
    fun `a finished action drops the families of its resources and keeps the rest`() {
        val engine = engine(body = serverActionDone)
        val api = api(engine)

        runBlocking { api.get<ActionResponseWrapper>("v1/servers/1") }
        runBlocking { api.get<ActionResponseWrapper>("v1/networks/1") }
        runBlocking { api.get<ActionResponseWrapper>("v1/zones/example.com") }
        api.waitForAction(1, null) { api.servers.action(it) }
        runBlocking { api.get<ActionResponseWrapper>("v1/servers/1") }
        runBlocking { api.get<ActionResponseWrapper>("v1/networks/1") }
        runBlocking { api.get<ActionResponseWrapper>("v1/zones/example.com") }

        assertEquals(2, engine.gets("v1/servers/1"))
        assertEquals(2, engine.gets("v1/networks/1"))
        assertEquals(1, engine.gets("v1/zones/example.com"))
    }

    @Test
    fun `a finished action that names no resource drops everything`() {
        val engine = engine(body = success)
        val api = api(engine)

        runBlocking { api.get<ActionResponseWrapper>("v1/zones/example.com") }
        api.waitForAction(1, null) { api.servers.action(it) }
        runBlocking { api.get<ActionResponseWrapper>("v1/zones/example.com") }

        assertEquals(2, engine.gets("v1/zones/example.com"))
    }

    @Test
    fun `concurrent reads of one path share one request`() =
        runBlocking {
            val engine =
                MockEngine {
                    delay(100)
                    respond("""{"name":"a"}""", HttpStatusCode.OK, json)
                }
            val api = api(engine)

            coroutineScope {
                repeat(5) {
                    launch { assertEquals(Thing("a"), api.get<Thing>("v1/things/1")) }
                }
            }

            assertEquals(1, engine.gets("v1/things/1"))
        }

    @Test
    fun `a cancelled reader does not fail the others`() =
        runBlocking {
            val engine =
                MockEngine {
                    delay(200)
                    respond("""{"name":"a"}""", HttpStatusCode.OK, json)
                }
            val api = api(engine)

            val first = async { api.get<Thing>("v1/things/1") }
            val second = async { api.get<Thing>("v1/things/1") }
            delay(50)
            first.cancel()

            assertEquals(Thing("a"), second.await())
            assertEquals(1, engine.gets("v1/things/1"))
        }

    @Test
    fun `an entry expires after the ttl`() =
        runBlocking {
            var now = 0L
            val engine = engine()
            // loads on this event loop: on IO, caffeine may stamp the write time after the clock moved
            val loadContext = coroutineContext[ContinuationInterceptor]!!
            val api = api(engine, HetznerApiCache(Duration.ofSeconds(60), Ticker { now }, loadContext))

            api.get<Thing>("v1/things/1")
            now = Duration.ofSeconds(59).toNanos()
            api.get<Thing>("v1/things/1")
            assertEquals(1, engine.gets("v1/things/1"))

            now = Duration.ofSeconds(60).toNanos()
            api.get<Thing>("v1/things/1")
            assertEquals(2, engine.gets("v1/things/1"))
        }

    @Test
    fun `a zero ttl reads live`() =
        runBlocking {
            val engine = engine()
            val api = api(engine, HetznerApiCache(Duration.ZERO))

            api.get<Thing>("v1/things/1")
            api.get<Thing>("v1/things/1")

            assertEquals(2, engine.gets("v1/things/1"))
        }

    @Test
    fun `instances built for one token share the cache`() =
        runBlocking {
            val token = "token-${UUID.randomUUID()}"
            val first = engine()
            val second = engine()

            HetznerApi(token, httpClientEngine = first).get<Thing>("v1/things/1")
            HetznerApi(token, httpClientEngine = second).get<Thing>("v1/things/1")

            assertEquals(1, first.gets("v1/things/1"))
            assertEquals(0, second.gets("v1/things/1"))
        }

    @Test
    fun `a write through one instance is seen by another`() =
        runBlocking {
            val token = "token-${UUID.randomUUID()}"
            val reader = engine()
            val writer = engine()

            val reading = HetznerApi(token, httpClientEngine = reader)
            reading.get<Thing>("v1/things/1")
            HetznerApi(token, httpClientEngine = writer).post<Thing>("v1/things")
            reading.get<Thing>("v1/things/1")

            assertEquals(2, reader.gets("v1/things/1"))
        }
}
