package de.solidblocks.cloud.model.servers

/**
 * Lifecycle status of a server. Persisted as its lowercase [literal]
 * (`provisioning`, `decommissioning`, `error`, `unknown`) in the
 * `servers.status` column. A freshly created server starts as [UNKNOWN].
 */
enum class ServerStatus {
    PROVISIONING,
    DECOMMISSIONING,
    ERROR,
    UNKNOWN,
    ;

    val literal: String get() = name.lowercase()

    companion object {
        fun fromLiteral(literal: String): ServerStatus =
            entries.firstOrNull { it.literal == literal }
                ?: throw IllegalArgumentException("unknown server status '$literal'")
    }
}
