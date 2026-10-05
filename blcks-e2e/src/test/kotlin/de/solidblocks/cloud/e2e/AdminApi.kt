package de.solidblocks.cloud.e2e

import io.kotest.matchers.shouldBe
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class AdminApi(
    private val baseUrl: String = API_URL,
    private val token: String = LOCAL_ADMIN_TOKEN,
) {
    private val http = HttpClient.newHttpClient()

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
