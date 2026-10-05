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

data class StatsSeries(
    val name: String,
    val labels: Map<String, String>,
    val points: List<StatsPoint>,
)

data class StatsPoint(
    val timestamp: Instant,
    val value: Double,
)

data class LogRecord(
    val time: Instant,
    val message: String,
    val fields: Map<String, String>,
)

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

    private val authorization =
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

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
            .header(LogsTenant.ACCOUNT_ID_HEADER, tenant.accountId.toString())
            .header(LogsTenant.PROJECT_ID_HEADER, tenant.projectId.toString())
            .header("Content-Type", "application/x-www-form-urlencoded")
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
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
        if (response.status != "success") {
            throw VictoriaLogsException(HttpURLConnection.HTTP_OK, response.error ?: body)
        }

        return response.data?.result.orEmpty().map { result ->
            StatsSeries(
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
            val values: List<List<JsonNode>> = emptyList(),
        )
    }

    companion object {
        const val CONNECT_TIMEOUT_SECONDS = 5L
        const val REQUEST_TIMEOUT_SECONDS = 15L
        private const val MILLIS_PER_SECOND = 1000

        private const val TIME_FIELD = "_time"
        private const val MESSAGE_FIELD = "_msg"

        private val RECORD_BOOKKEEPING = setOf(TIME_FIELD, MESSAGE_FIELD, "_stream", "_stream_id")

        private val RECORD_TYPE = object : TypeReference<Map<String, JsonNode>>() {}
    }
}
