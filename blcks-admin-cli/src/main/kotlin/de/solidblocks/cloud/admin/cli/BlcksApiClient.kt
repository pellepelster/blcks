package de.solidblocks.cloud.admin.cli

import de.solidblocks.cloud.admin.cli.api.AdminControllerApi
import de.solidblocks.cloud.admin.cli.api.HetznerCloudProviderControllerApi
import de.solidblocks.cloud.admin.cli.api.LibvirtProviderControllerApi
import okhttp3.OkHttpClient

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
    val hetznerCloudProvider = HetznerCloudProviderControllerApi(baseUrl, httpClient)
    val libvirtProvider = LibvirtProviderControllerApi(baseUrl, httpClient)
}
