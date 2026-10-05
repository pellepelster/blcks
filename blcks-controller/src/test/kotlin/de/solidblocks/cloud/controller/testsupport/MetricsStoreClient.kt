package de.solidblocks.cloud.controller.testsupport

import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration.ofSeconds

class MetricsStoreClient(
    private val baseUrl: String,
) {
    fun query(query: String): List<Map<String, String>> {
        val response =
            HttpClient
                .newBuilder()
                .connectTimeout(ofSeconds(5))
                .build()
                .send(
                    HttpRequest
                        .newBuilder(URI("${baseUrl.trimEnd('/')}/api/v1/series?match[]=${URLEncoder.encode(query, Charsets.UTF_8)}"))
                        .timeout(ofSeconds(10))
                        .GET()
                        .build(),
                    HttpResponse.BodyHandlers.ofString(),
                )

        check(response.statusCode() == 200) { "query failed with ${response.statusCode()}: ${response.body()}" }

        val data = ObjectMapper().readTree(response.body())["data"] ?: return emptyList()
        return data.map { series -> series.properties().associate { it.key to it.value.asText() } }
    }
}
