package de.solidblocks.victorialogs

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64

class VictoriaLogsException(
    val status: Int,
    message: String,
) : RuntimeException("victorialogs request failed ($status): $message")

/**
 * One series of a stats result. [name] is the aggregation it came from (e.g. `requests` for
 * `count() requests`), which is what tells the aggregations of a multi-function stats pipe apart.
 */
data class StatsSeries(
    val name: String,
    val labels: Map<String, String>,
    val points: List<StatsPoint>,
)

data class StatsPoint(
    val timestamp: Instant,
    val value: Double,
)

/**
 * One record as the store answers it: when it was written, its message, and every other field
 * it carries - what the writer labelled it with, minus the store's own stream bookkeeping.
 */
data class LogRecord(
    val time: Instant,
    val message: String,
    val fields: Map<String, String>,
)

/**
 * Nothing here connects at construction time and nothing is scheduled, so the manager needs no
 * openapi-profile guard the way [de.solidblocks.caddy.CaddyManager]'s callers do. A warmup or
 * health ping added later would need one.
 */
class VictoriaLogsManager(
    url: String,
    username: String,
    password: String,
    private val httpClient: HttpClient =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS)).build(),
) {
    val url: String = url.trimEnd('/')

    private val mapper: ObjectMapper =
        jacksonObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    // sent preemptively: the jdk's Authenticator only answers a 401 challenge, which
    // would cost an extra round trip on every query
    private val authorization =
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    /**
     * Runs a LogsQL [query], which must carry a `stats` pipe, over `[start, end)` bucketed
     * by [step]. Buckets without matching records are absent from the result rather than
     * zero, so callers that need a dense grid fill the gaps themselves.
     */
    fun statsQueryRange(
        query: String,
        start: Instant,
        end: Instant,
        step: Duration,
        tenant: LogsTenant,
    ): List<StatsSeries> =
        parse(
            execute(
                request(
                    "/select/logsql/stats_query_range",
                    tenant,
                    "query" to query,
                    "start" to start.epochSecond.toString(),
                    "end" to end.epochSecond.toString(),
                    "step" to "${step.seconds}s",
                ),
            ),
        )

    /**
     * The records a LogsQL [query] matches in `[start, end)`, in whatever order the query's own
     * pipes leave them - the store sorts nothing on its own. [limit] and [offset] page through
     * the result; either is left to the store's default when null.
     */
    fun query(
        query: String,
        start: Instant,
        end: Instant,
        limit: Int?,
        offset: Int?,
        tenant: LogsTenant,
    ): List<LogRecord> =
        parseRecords(
            execute(
                request(
                    "/select/logsql/query",
                    tenant,
                    "query" to query,
                    "start" to start.epochSecond.toString(),
                    "end" to end.epochSecond.toString(),
                    *listOfNotNull(
                        limit?.let { "limit" to it.toString() },
                        offset?.let { "offset" to it.toString() },
                    ).toTypedArray(),
                ),
            ),
        )

    private fun request(
        path: String,
        tenant: LogsTenant,
        vararg params: Pair<String, String>,
    ): HttpRequest =
        HttpRequest
            .newBuilder(URI.create("$url$path"))
            .header("Authorization", authorization)
            // the store files records per tenant and answers per tenant; the controller's
            // account passes these through, so it names the one it means
            .header(LogsTenant.ACCOUNT_ID_HEADER, tenant.accountId.toString())
            .header(LogsTenant.PROJECT_ID_HEADER, tenant.projectId.toString())
            .header("Content-Type", "application/x-www-form-urlencoded")
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
            // POST, so a query does not end up in a url a proxy may log or truncate
            .POST(HttpRequest.BodyPublishers.ofString(form(*params)))
            .build()

    private fun execute(request: HttpRequest): String {
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw VictoriaLogsException(response.statusCode(), response.body())
        }
        return response.body()
    }

    private fun parse(body: String): List<StatsSeries> {
        val response = mapper.readValue(body, StatsQueryRangeResponse::class.java)
        // a rejected query answers 200 with status=error, so the http code is not enough
        if (response.status != "success") {
            throw VictoriaLogsException(HttpURLConnection.HTTP_OK, response.error ?: body)
        }

        return response.data?.result.orEmpty().map { result ->
            StatsSeries(
                // the aggregation's name rides in the labels; it is not a group key
                name = result.metric["__name__"] ?: "",
                labels = result.metric - "__name__",
                points =
                    result.values.mapNotNull { point ->
                        if (point.size < 2) return@mapNotNull null
                        val value = point[1].asText().toDoubleOrNull() ?: return@mapNotNull null
                        StatsPoint(Instant.ofEpochMilli((point[0].asDouble() * MILLIS_PER_SECOND).toLong()), value)
                    },
            )
        }
    }

    /**
     * The query endpoint answers one json document per line rather than the stats envelope,
     * and a rejected query answers a non-2xx status, so [execute] has already caught that.
     */
    private fun parseRecords(body: String): List<LogRecord> =
        body
            .lineSequence()
            .filter { it.isNotBlank() }
            .map { line ->
                val record: Map<String, JsonNode> =
                    runCatching { mapper.readValue(line, RECORD_TYPE) }
                        .getOrElse { throw VictoriaLogsException(HttpURLConnection.HTTP_OK, "unreadable record: $line") }
                LogRecord(
                    time = record[TIME_FIELD]?.asText()?.let { Instant.parse(it) } ?: Instant.EPOCH,
                    message = record[MESSAGE_FIELD]?.asText().orEmpty(),
                    fields =
                        record
                            .filterKeys { it !in RECORD_BOOKKEEPING }
                            .mapValues { (_, value) -> if (value.isTextual) value.asText() else value.toString() },
                )
            }.toList()

    private fun form(vararg params: Pair<String, String>) =
        params.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
        }

    private data class StatsQueryRangeResponse(
        val status: String? = null,
        val data: Data? = null,
        val error: String? = null,
    ) {
        data class Data(
            val result: List<Result> = emptyList(),
        )

        data class Result(
            val metric: Map<String, String> = emptyMap(),
            // heterogeneous pairs of [timestamp, "value"], hence untyped nodes
            val values: List<List<JsonNode>> = emptyList(),
        )
    }

    companion object {
        const val CONNECT_TIMEOUT_SECONDS = 5L
        const val REQUEST_TIMEOUT_SECONDS = 15L
        private const val MILLIS_PER_SECOND = 1000

        private const val TIME_FIELD = "_time"
        private const val MESSAGE_FIELD = "_msg"

        /** What the store adds to a record for its own filing; not something a writer labelled it with. */
        private val RECORD_BOOKKEEPING = setOf(TIME_FIELD, MESSAGE_FIELD, "_stream", "_stream_id")

        private val RECORD_TYPE = object : TypeReference<Map<String, JsonNode>>() {}
    }
}
