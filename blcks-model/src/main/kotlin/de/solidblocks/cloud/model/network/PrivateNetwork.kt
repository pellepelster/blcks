package de.solidblocks.cloud.model.network

/**
 * The addresses the servers of one environment hold on the private network of that environment.
 *
 * One plan for every environment, because each environment has a network of its own at its
 * provider: two environments hold the same addresses and never meet.
 *
 * The address is what blcks wants the machine to have. It is given when the server row is made and
 * it does not change, thus a re-created machine comes back at the same address. What a machine
 * reports back goes to `servers.ip_address_v4` instead, which is the public address.
 *
 * [SUBNET] starts above the first address of [NETWORK], which the provider keeps as the gateway.
 * Thus each address in [SUBNET] above its own network address can be given out, and the allocation
 * needs no exception. A second subnet, if one becomes necessary, goes at `10.0.2.0/24`.
 */
object PrivateNetwork {
    /** The network of one environment. */
    const val NETWORK = "10.0.0.0/16"

    /** The one subnet of [NETWORK] that holds the servers. A provider names a subnet by its range. */
    const val SUBNET = "10.0.1.0/24"

    private const val PREFIX = "10.0.1."

    /** The lowest address a server gets: 0 is the network address of [SUBNET]. */
    const val FIRST_SERVER_INDEX = 1

    /** The highest, which leaves 10.0.1.255 alone. */
    const val LAST_SERVER_INDEX = 254

    /**
     * The [index]th address in [SUBNET]. Allocation works in indexes, because a lowest-free search
     * over integers is clearer than the same search over dotted quads.
     */
    fun serverAddress(index: Int): String {
        require(index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) {
            "server index $index is outside $FIRST_SERVER_INDEX..$LAST_SERVER_INDEX"
        }
        return "$PREFIX$index"
    }

    /** The index [address] was built from, or null if it is not an address of [SUBNET]. */
    fun serverIndex(address: String): Int? {
        if (!address.startsWith(PREFIX)) return null
        val index = address.removePrefix(PREFIX).toIntOrNull() ?: return null
        return if (index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) index else null
    }

    /**
     * The lowest address none of [taken] holds. A destroyed server gives its address back, thus an
     * environment that makes and removes servers does not run the range out.
     *
     * Throws when every address is taken. The server limit of an environment is decided before this
     * is asked (see `ServerService.create`), and it is far below the count of addresses here, thus
     * a full subnet is a fault in the configuration.
     */
    fun nextFreeAddress(taken: Collection<String>): String {
        val used = taken.mapNotNull { serverIndex(it) }.toSet()

        for (index in FIRST_SERVER_INDEX..LAST_SERVER_INDEX) {
            if (index !in used) return serverAddress(index)
        }

        throw IllegalStateException("every address in $SUBNET is taken")
    }
}
