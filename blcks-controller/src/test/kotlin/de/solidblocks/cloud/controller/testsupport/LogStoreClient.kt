package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.victorialogs.LogsTenant
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration.ofSeconds

/**
 * Reads records back out of a VictoriaLogs instance, for the integration tests that assert a
 * machine's shipper reached one. [baseUrl] is the store's own port, not its proxy: vmauth turns a
 * machine's token into a tenant, and a test that names the tenant talks past it.
 */
class LogStoreClient(
    private val baseUrl: String,
) {
    /** The records matching [query] in [tenant], one json document per line, as LogsQL answers. */
    fun query(
        query: String,
        tenant: LogsTenant,
        limit: Int = 50,
    ): List<String> {
        val response =
            HttpClient
                .newBuilder()
                .connectTimeout(ofSeconds(5))
                .build()
                .send(
                    HttpRequest
                        .newBuilder(URI("${baseUrl.trimEnd('/')}/select/logsql/query"))
                        .timeout(ofSeconds(10))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header(LogsTenant.ACCOUNT_ID_HEADER, tenant.accountId.toString())
                        .header(LogsTenant.PROJECT_ID_HEADER, tenant.projectId.toString())
                        .POST(
                            HttpRequest.BodyPublishers.ofString(
                                "query=${URLEncoder.encode(query, Charsets.UTF_8)}&limit=$limit",
                            ),
                        ).build(),
                    HttpResponse.BodyHandlers.ofString(),
                )

        check(response.statusCode() == 200) { "query failed with ${response.statusCode()}: ${response.body()}" }
        return response.body().lines().filter { it.isNotBlank() }
    }
}
