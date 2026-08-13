package de.solidblocks.cloud.admin.cli

import de.solidblocks.cloud.admin.cli.api.AdminControllerApi
import okhttp3.OkHttpClient

/**
 * Builds the generated API clients, configured to talk to [baseUrl] and to send
 * the admin API [token] on every request using the backend's `Admin`
 * authorization scheme (`Authorization: Admin <token>`).
 */
class BlcksApiClient(
    baseUrl: String,
    token: String,
) {
    private val httpClient =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val request =
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Admin $token")
                        .build()
                chain.proceed(request)
            }.build()

    val admin = AdminControllerApi(baseUrl, httpClient)
}
