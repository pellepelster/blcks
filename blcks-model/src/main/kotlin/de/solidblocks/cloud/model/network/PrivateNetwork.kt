package de.solidblocks.cloud.model.network

object PrivateNetwork {
    const val NETWORK = "10.0.0.0/16"

    const val SUBNET = "10.0.1.0/24"

    private const val PREFIX = "10.0.1."

    const val FIRST_SERVER_INDEX = 1

    const val LAST_SERVER_INDEX = 254

    fun serverAddress(index: Int): String {
        require(index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) {
            "server index $index is outside $FIRST_SERVER_INDEX..$LAST_SERVER_INDEX"
        }
        return "$PREFIX$index"
    }

    fun serverIndex(address: String): Int? {
        if (!address.startsWith(PREFIX)) return null
        val index = address.removePrefix(PREFIX).toIntOrNull() ?: return null
        return if (index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) index else null
    }

    fun nextFreeAddress(taken: Collection<String>): String {
        val used = taken.mapNotNull { serverIndex(it) }.toSet()

        for (index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) {
            if (index !in used) return serverAddress(index)
        }

        throw IllegalStateException("every address in $SUBNET is taken")
    }
}
