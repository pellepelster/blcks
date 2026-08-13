package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI

@ConfigurationProperties(prefix = "solidblocks")
data class SolidblocksBaseConfiguration(
    val instance: String = "local",
    val prod: Boolean = false,
    val secretKeys: Map<Int, String> = mapOf(1 to INSECURE_DEFAULT_SECRET_KEY),
    val rootDomain: String = "blcks.local",
    /**
     * IPv4 addresses this controller is reachable at (what customer domains must
     * point to with an A record), comma separated. When empty,
     * [effectiveIpAddressesV4] falls back to the address of the system's primary
     * network interface.
     */
    val ipAddressesV4: List<String> = emptyList(),
    /**
     * IPv6 addresses this controller is reachable at (AAAA records), comma
     * separated. Optional: when empty no AAAA record is expected of a domain.
     */
    val ipAddressesV6: List<String> = emptyList(),
    /** Address other components (e.g. Caddy) use to reach this application. */
    val localAddress: String = "http://localhost:8080",
    /**
     * Serve the environment over plain http: no certificates are requested and
     * generated urls stay http. Meant for environments without public dns, where
     * a certificate cannot be issued.
     */
    val sslDisable: Boolean = false,
    val debug: Boolean = false,
    val diffCheckInterval: Int = 30,
    /** Health check cadence (seconds) while an entity is healthy. */
    val healthCheckInterval: Int = 30,
    /** Health check cadence (seconds) while an entity is not healthy, for faster recovery detection. */
    val healthCheckFailedInterval: Int = 15,
    val ansibleEventsUrl: String = "http://localhost:8080/api/v1/ansible/events",
    /** How often a requested takeout is retried until it completes (seconds). */
    val takeoutInterval: Int = 60,
    /** Days a finished takeout stays downloadable before its archive is deleted. */
    val takeoutRetentionDays: Int = 7,
    /**
     * Minutes after which a takeout still `running` is treated as abandoned. Must exceed
     * the job's lock duration, or a slow export would be failed while it is still writing.
     */
    val takeoutStaleMinutes: Int = 60,
) {
    /** The configured [ipAddressesV4], or the primary interface address when none are configured. */
    val effectiveIpAddressesV4: List<String> by lazy {
        ipAddressesV4.cleaned().ifEmpty { listOf(primaryIpAddress()) }
    }

    /** The configured [ipAddressesV6]; empty when none are configured — there is no meaningful fallback. */
    val effectiveIpAddressesV6: List<String> by lazy { ipAddressesV6.cleaned() }

    val activeKeyVersion: Int get() = secretKeys.keys.max()

    val activeKey: String get() = secretKeys.getValue(activeKeyVersion)

    fun keyForVersion(version: Int): String =
        secretKeys[version] ?: throw IllegalStateException("no encryption key configured for key version $version")

    init {
        require(rootDomain.isNotBlank()) { "solidblocks.root-domain must not be blank" }
        require(localAddress.isNotBlank()) { "solidblocks.local-address must not be blank" }
        require(!URI(localAddress).host.isNullOrBlank()) { "solidblocks.local-address must be an absolute url" }
        require(secretKeys.isNotEmpty()) { "solidblocks.secret-keys must contain at least one key" }
        require(secretKeys.keys.all { it >= 1 }) { "solidblocks.secret-keys versions must be >= 1" }
        require(secretKeys.values.none { it.isBlank() }) { "solidblocks.secret-keys must not contain blank keys" }
        // Older versions may still hold the insecure default while their rows await rotation; only
        // the active key (used for new encryption) must be a real secret in production.
        require(!prod || activeKey != INSECURE_DEFAULT_SECRET_KEY) {
            "the active key (highest version) in solidblocks.secret-keys must be non-default when solidblocks.prod=true"
        }
    }

    companion object {
        const val INSECURE_DEFAULT_SECRET_KEY = "insecure-default-secret-key"
    }

    fun scheme() = if (sslDisable) "http" else "https"
}

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }

/**
 * The address of the system's primary network interface: connecting a UDP socket
 * sends no packets but selects the interface the default route would use. Falls
 * back to the local host address when there is no route at all.
 */
private fun primaryIpAddress(): String =
    runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            socket.localAddress.hostAddress
        }
    }.getOrElse { InetAddress.getLocalHost().hostAddress }
