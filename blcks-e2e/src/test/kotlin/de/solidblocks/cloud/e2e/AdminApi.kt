package de.solidblocks.cloud.e2e

import io.kotest.matchers.shouldBe
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * The platform admin's side of a journey, against the local backend's admin API. The token is the
 * one `application-local.yml` fixes for the local stack.
 */
class AdminApi(
    private val baseUrl: String = API_URL,
    private val token: String = LOCAL_ADMIN_TOKEN,
) {
    private val http = HttpClient.newHttpClient()

    /**
     * Marks the tenant's domain verified on the admin's word. A journey cannot publish the TXT
     * record a tenant would: the custom domain zone resolves nowhere, and the browser's resolver
     * rules do not reach the backend's resolver.
     */
    fun verifyDomain(
        tenant: String,
        domain: String,
    ) {
        val request =
            HttpRequest
                .newBuilder(URI.create("$baseUrl/api/v1/admin/tenants/${segment(tenant)}/domains/${segment(domain)}/verify"))
                .header("Authorization", "Admin $token")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build()

        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        response.statusCode() shouldBe 200
    }

    private fun segment(value: String) = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {
        private const val LOCAL_ADMIN_TOKEN = "aaaa-bbbb-cccc"
    }
}
