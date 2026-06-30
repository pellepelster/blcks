package de.solidblocks.cloud.model.servers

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
