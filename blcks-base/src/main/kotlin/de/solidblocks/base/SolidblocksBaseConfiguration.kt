package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks")
data class SolidblocksBaseConfiguration(
    val instance: String = "local",
    val prod: Boolean = false,
    val secretKeys: Map<Int, String> = mapOf(1 to INSECURE_DEFAULT_SECRET_KEY),
    val rootDomain: String = "blcks.local",
    /**
     * Serve the environment over plain http: no certificates are requested and
     * generated urls stay http. Meant for environments without public dns, where
     * a certificate cannot be issued.
     */
    val sslDisable: Boolean = false,
    val debug: Boolean = false,
) {
    val activeKeyVersion: Int get() = secretKeys.keys.max()

    val activeKey: String get() = secretKeys.getValue(activeKeyVersion)

    fun keyForVersion(version: Int): String =
        secretKeys[version] ?: throw IllegalStateException("no encryption key configured for key version $version")

    init {
        require(rootDomain.isNotBlank()) { "solidblocks.root-domain must not be blank" }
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
