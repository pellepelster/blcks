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
    // The generated client enqueues every call, and okhttp's own dispatcher threads are
    // non-daemon with a 60s keep-alive - which is how long the jvm would wait after the last
    // command before exiting. A one-shot cli has nothing to keep alive, so daemon threads.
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
