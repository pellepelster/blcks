package de.solidblocks.hetzner.cloud

import de.solidblocks.hetzner.cloud.resources.ActionResponseWrapper
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class HetznerApiCacheTest {
    @Serializable
    data class Thing(
        val name: String,
    )

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val success = """{"action":{"command":"x","id":1,"progress":100,"resources":[],"started":"now","status":"success"}}"""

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
    fun `a write drops every entry`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/things/1")
            api.get<Thing>("v1/others/2")
            api.post<Thing>("v1/things")
            api.get<Thing>("v1/things/1")
            api.get<Thing>("v1/others/2")

            assertEquals(2, engine.gets("v1/things/1"))
            assertEquals(2, engine.gets("v1/others/2"))
        }

    @Test
    fun `a delete drops the cache`() =
        runBlocking {
            val engine = engine()
            val api = api(engine)

            api.get<Thing>("v1/things/1")
            api.delete("v1/things/1")
            api.get<Thing>("v1/things/1")

            assertEquals(2, engine.gets("v1/things/1"))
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
    fun `a finished action drops the cache`() {
        val engine = engine(body = success)
        val api = api(engine)

        runBlocking { api.get<ActionResponseWrapper>("v1/servers/1") }
        api.waitForAction(1, null) { api.servers.action(it) }
        runBlocking { api.get<ActionResponseWrapper>("v1/servers/1") }

        assertEquals(2, engine.gets("v1/servers/1"))
    }

    @Test
    fun `an entry expires after the ttl`() =
        runBlocking {
            var now = 0L
            val engine = engine()
            val api = api(engine, HetznerApiCache(Duration.ofSeconds(60)) { now })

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
