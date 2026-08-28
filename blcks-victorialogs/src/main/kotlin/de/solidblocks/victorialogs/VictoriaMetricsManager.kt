package de.solidblocks.victorialogs

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64

/** One series a range query answered: the labels that identify it, and its points in bucket order. */
data class MetricSeries(
    val labels: Map<String, String>,
    val points: List<MetricPoint>,
)

data class MetricPoint(
    val timestamp: Instant,
    val value: Double,
)

class VictoriaMetricsException(
    message: String,
) : RuntimeException(message)

/**
 * Reads the machines' metrics back out of the store, through the same vmauth the log queries go
 * through and with the same account: one proxy in front of both stores, routing by path.
 *
 * The controller queries for whatever tenant it was asked about, the way it does for logs - the
 * tenant label is what a *machine* is held to when writing, not what the controller is limited to
 * when reading. Whoever builds a query here is responsible for naming the deployment it is about.
 */
class VictoriaMetricsManager(
    url: String,
    username: String,
    password: String,
    private val httpClient: HttpClient =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS)).build(),
) {
    val url: String = url.trimEnd('/')

    private val mapper = jacksonObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    // sent preemptively, for the reason VictoriaLogsManager sends it that way
    private val authorization =
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    /**
     * Runs a PromQL [query] over `[start, end]` bucketed by [step]. A bucket the query answers
     * nothing for is absent rather than zero, so a caller that needs a dense grid fills the gaps
     * itself - the same contract the log store's range query has.
     */
    fun queryRange(
        query: String,
        start: Instant,
        end: Instant,
        step: Duration,
    ): List<MetricSeries> {
        val request =
            HttpRequest
                .newBuilder(URI("$url$QUERY_RANGE_PATH"))
                .timeout(Duration.ofSeconds(READ_TIMEOUT_SECONDS))
                .header("Authorization", authorization)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        form(
                            "query" to query,
                            "start" to start.epochSecond.toString(),
                            "end" to end.epochSecond.toString(),
                            "step" to "${step.seconds}s",
                        ),
                    ),
                ).build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) {
            throw VictoriaMetricsException("the metric store answered ${response.statusCode()}: ${response.body().take(ERROR_BODY_CHARS)}")
        }

        return parse(response.body())
    }

    private fun parse(body: String): List<MetricSeries> {
        val root = runCatching { mapper.readTree(body) }.getOrNull() ?: return emptyList()
        val result = root.path("data").path("result")
        if (!result.isArray) return emptyList()

        return result.map { series ->
            MetricSeries(
                labels = series.path("metric").properties().associate { it.key to it.value.asText() },
                points = series.path("values").mapNotNull { it.toPoint() },
            )
        }
    }

    /** `[<unix seconds>, "<value>"]`, the shape the prometheus api answers a range query in. */
    private fun JsonNode.toPoint(): MetricPoint? {
        if (!isArray || size() < 2) return null
        val value = get(1).asText().toDoubleOrNull() ?: return null
        // NaN is what a query answers for a bucket it could not compute; it is not a reading
        if (value.isNaN()) return null
        return MetricPoint(Instant.ofEpochSecond(get(0).asLong()), value)
    }

    private fun form(vararg params: Pair<String, String>) =
        params.joinToString("&") { (name, value) ->
            "${URLEncoder.encode(name, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
        }

    companion object {
        /** Where the prometheus range query lives; vmauth routes it to the metric store. */
        const val QUERY_RANGE_PATH = "/api/v1/query_range"

        private const val CONNECT_TIMEOUT_SECONDS = 5L

        private const val READ_TIMEOUT_SECONDS = 30L

        private const val ERROR_BODY_CHARS = 200
    }
}
