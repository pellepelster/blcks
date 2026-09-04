package de.solidblocks.cloud.controller.testsupport

import org.springframework.test.context.DynamicPropertyRegistry
import java.net.ServerSocket

/**
 * What a libvirt integration test has to know about the machine it runs on and the local stack
 * beside it: which addresses the two sides of the log store are reached at, and which properties
 * the controller has to be started with to use them.
 *
 * It lives here rather than in one test because every libvirt test needs the same answers, and
 * two tests deriving the gateway differently would ship to two different addresses - one of which
 * is nowhere.
 */
object LibVirtStack {
    /** The provider such a test registers; `mise dev:seed` registers the same one. */
    const val PROVIDER = "libvirt-local"

    /** The network `LibvirtVm` attaches a domain to unless it is told another one. */
    private const val NETWORK = "default"

    private const val DEFAULT_GATEWAY = "192.168.122.1"

    /** The ports `environments/local/docker-compose.core.yml` publishes the log store on. */
    private const val VMAUTH_PORT = 9428

    private const val STORE_PORT = 9430

    /** The metric store's own port, published on the loopback beside the log store's. */
    private const val METRICS_STORE_PORT = 8429

    /**
     * A port free now, claimed and released again. The machine has to be told where to post its
     * ansible events before the context exists, so the port cannot be discovered afterwards; one
     * free now is free a moment later on a machine running one test.
     */
    fun freePort(): Int = ServerSocket(0).use { it.localPort }

    /**
     * Where the machine ships to. `localhost` inside the domain is the domain itself, so the store
     * is named by the address the host answers on for the network the domain is attached to - read
     * from libvirt rather than assumed.
     */
    val ingestUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_INGEST_URL") ?: "http://${gateway()}:$VMAUTH_PORT"
    }

    /** Where the controller reads: the same vmauth, from this side of the bridge. */
    val queryUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_QUERY_URL") ?: "http://localhost:$VMAUTH_PORT"
    }

    /** Where a test reads: the store itself, which answers for any tenant it is asked for. */
    val storeUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIALOGS_STORE_URL") ?: "http://localhost:$STORE_PORT"
    }

    /** Where a test reads a machine's series back: the metric store itself, past vmauth. */
    val metricsStoreUrl: String by lazy {
        System.getenv("BLCKS_TEST_VICTORIAMETRICS_STORE_URL") ?: "http://localhost:$METRICS_STORE_PORT"
    }

    /**
     * The properties the controller is started with for [serverPort]: where the machine posts its
     * ansible events, and the two sides of the log store, set apart the way the properties are -
     * the controller reads over the host's own loopback, the machine writes over the bridge.
     * Pinned rather than left to resolve, so the test names the gateway libvirt reports instead of
     * whichever address the host routes out of.
     *
     * The signing key and password are the local stack's own, so the machine's token is one its
     * vmauth verifies and the records land in the deployment's tenant.
     */
    fun properties(
        registry: DynamicPropertyRegistry,
        serverPort: Int,
        ansibleEventsUrl: String,
    ) {
        registry.add("server.port") { serverPort }
        registry.add("solidblocks.addresses.ansible-events-url") { ansibleEventsUrl }
        // the machine posts its sbom itself, unlike its ansible events, which the control node
        // posts - so this side is named by the gateway and not by the loopback
        registry.add("solidblocks.addresses.syft-reports-url") { "http://${gateway()}:$serverPort/api/v1/syft/reports" }
        registry.add("victorialogs.url") { queryUrl }
        registry.add("victorialogs.ingest-url") { ingestUrl }
        registry.add("victorialogs.password") { LocalProfile["victorialogs.password"] }
        registry.add("victorialogs.signing-key") { LocalProfile["victorialogs.signing-key"] }
        // the metric store is behind the same vmauth, so a machine reaches it over the bridge too
        registry.add("victorialogs.metrics-ingest-url") { ingestUrl }
    }

    /**
     * The gateway of the libvirt network the domains are attached to, which is this host. Falls
     * back to libvirt's own default for that network, which is what a machine with no answer from
     * `virsh` would have anyway.
     */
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

    /** The libvirt server types `mise dev:seed` creates. */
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
