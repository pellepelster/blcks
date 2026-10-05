package de.solidblocks.cloud.admin.cli

import de.solidblocks.cloud.admin.cli.api.AdminControllerApi
import de.solidblocks.cloud.admin.cli.api.AwsProviderControllerApi
import de.solidblocks.cloud.admin.cli.api.HetznerCloudProviderControllerApi
import de.solidblocks.cloud.admin.cli.api.LibvirtProviderControllerApi
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.Executors

class BlcksApiClient(
    baseUrl: String,
    token: String,
) {
    private val httpClient =
        OkHttpClient
            .Builder()
            .dispatcher(
                Dispatcher(
                    Executors.newCachedThreadPool { runnable ->
                        Thread(runnable, "OkHttp Dispatcher").apply { isDaemon = true }
                    },
                ),
            ).addInterceptor { chain ->
                val request =
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Admin $token")
                        .build()
                chain.proceed(request)
            }.build()

    val admin = AdminControllerApi(baseUrl, httpClient)
    val awsProvider = AwsProviderControllerApi(baseUrl, httpClient)
    val hetznerCloudProvider = HetznerCloudProviderControllerApi(baseUrl, httpClient)
    val libvirtProvider = LibvirtProviderControllerApi(baseUrl, httpClient)
}
