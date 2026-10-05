package de.solidblocks.cloud.controller.testsupport

import org.springframework.test.context.DynamicPropertyRegistry
import java.net.ServerSocket

object LibVirtStack {
    const val PROVIDER = "libvirt-local"

    private const val NETWORK = "default"

    private const val DEFAULT_GATEWAY = "192.168.122.1"

    private const val VMAUTH_PORT = 9428

    private const val STORE_PORT = 9430

    private const val METRICS_STORE_PORT = 8429

    fun freePort(): Int = ServerSocket(0).use { it.localPort }

    val ingestUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_INGEST_URL") ?: "http://${gateway()}:$VMAUTH_PORT"
    }

    val queryUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_QUERY_URL") ?: "http://localhost:$VMAUTH_PORT"
    }

    val storeUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_STORE_URL") ?: "http://localhost:$STORE_PORT"
    }

    val metricsStoreUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIAMETRICS_STORE_URL") ?: "http://localhost:$METRICS_STORE_PORT"
    }

    fun properties(
        registry: DynamicPropertyRegistry,
        serverPort: Int,
    ) {
        registry.add("server.port") { serverPort }
        registry.add("solidblocks.addresses.base-address") { "${gateway()}:$serverPort" }
        registry.add("victorialogs.url") { queryUrl }
        registry.add("victorialogs.ingest-url") { ingestUrl }
        registry.add("victorialogs.password") { LocalProfile["victorialogs.password"] }
        registry.add("victorialogs.signing-key") { LocalProfile["victorialogs.signing-key"] }
        registry.add("victorialogs.metrics-ingest-url") { ingestUrl }
    }

    private fun gateway(): String {
        val xml =
            runCatching {
                val process =
                    ProcessBuilder("virsh", "-c", "qemu:///system", "net-dumpxml", NETWORK)
                        .redirectErrorStream(true)
                        .start()
                val output = process.inputStream.bufferedReader().readText()
                process.waitFor()
                output
            }.getOrDefault("")

        return Regex("<ip address='([^']+)'").find(xml)?.groupValues?.get(1) ?: DEFAULT_GATEWAY
    }

    fun serverTypes(): List<Map<String, Any>> =
        listOf(
            serverType("small", cpus = 2, memory = 2048, diskSize = 8),
            serverType("large", cpus = 4, memory = 4096, diskSize = 16),
        )

    private fun serverType(
        name: String,
        cpus: Int,
        memory: Int,
        diskSize: Int,
    ): Map<String, Any> =
        mapOf(
            "name" to name,
            "provider" to PROVIDER,
            "cpus" to cpus,
            "memory" to memory,
            "diskSize" to diskSize,
            "diskType" to "ssd",
        )
}
