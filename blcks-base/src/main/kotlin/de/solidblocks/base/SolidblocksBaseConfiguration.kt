package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks")
data class SolidblocksBaseConfiguration(
    val instance: String = "local",
    /**
     * When true, construction fails if the active key of [secretKeys] is
     * [INSECURE_DEFAULT_SECRET_KEY]. False here for unit tests; the controller's application.yml
     * sets it to true, and only the local, test and openapi profiles set it back to false.
     */
    val prod: Boolean = false,
    /**
     * Keys of the secrets table, by key version. The highest version encrypts, each version
     * decrypts the rows written with it, and `SecretService.rotateSecretKeys` moves older rows to
     * the highest version at startup. A bound map replaces this default completely, so a
     * deployment that adds a key must also list version 1 while rows or backups still use it.
     * Deployed environments set them as `SOLIDBLOCKS_SECRETKEYS_<version>`.
     */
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

    /**
     * Whether [name] is the root domain or a name below it. Every name below the root domain is
     * the platform's: the hosts it serves itself, the page hosts `<page>.<tenant>.<root>` and
     * the service hosts `<service>.<environment>.<tenant>.<root>`, all of which the wildcard
     * record of the zone points at the platform. A tenant that could register one as a custom
     * domain would have the proxy serve its content under another tenant's name, so
     * `DomainService` refuses these and `CaddyProxyManager` routes none of them.
     *
     * Case-insensitive, as domain names are.
     */
    fun isPlatformDomain(name: String): Boolean {
        val root = rootDomain.lowercase()
        val candidate = name.trim().lowercase()
        return candidate == root || candidate.endsWith(".$root")
    }
}
