package de.solidblocks.cloud.model.connect

/**
 * The addresses inside a connect tunnel.
 *
 * Every server uses the same network and is always [SERVER_ADDRESS] in it. That is not a collision:
 * the CLI runs each tunnel in its own userspace network stack, so two tunnels share no routing
 * table and nothing outside that process sees either address.
 *
 * A device keeps its address while it is enrolled, so a server's peer list changes only when a
 * device is added or removed.
 */
object ConnectNetwork {
    /** Written into the wireguard configuration of every server. */
    const val NETWORK = "10.190.0.0/16"

    /** The server's own address inside the tunnel. */
    const val SERVER_ADDRESS = "10.190.0.1"

    /**
     * What the server's interface is configured with: its address and the prefix of the whole
     * network. The prefix covers the device addresses, so an answer is routed into the tunnel.
     */
    const val SERVER_INTERFACE_ADDRESS = "$SERVER_ADDRESS/16"

    /** The udp port a server's wireguard listens on. */
    const val LISTEN_PORT = 51820

    private const val FIRST_OCTET = 10
    private const val SECOND_OCTET = 190

    /** The lowest address a device gets: 0 is the network and 1 is the server. */
    const val FIRST_DEVICE_INDEX = 2

    /** The highest, leaving 10.190.255.255 alone. */
    const val LAST_DEVICE_INDEX = 65534

    /**
     * The [index]th address in the network. Allocation works in indexes, because a lowest-free
     * search over integers is clearer than the same search over dotted quads.
     */
    fun deviceAddress(index: Int): String {
        require(index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) {
            "device index $index is outside $FIRST_DEVICE_INDEX..$LAST_DEVICE_INDEX"
        }
        return "$FIRST_OCTET.$SECOND_OCTET.${index / 256}.${index % 256}"
    }

    /** The index [address] was built from, or null if it is not an address of this network. */
    fun deviceIndex(address: String): Int? {
        val octets = address.split(".").mapNotNull { it.toIntOrNull() }
        if (octets.size != 4) return null
        if (octets[0] != FIRST_OCTET || octets[1] != SECOND_OCTET) return null
        if (octets[2] !in 0..255 || octets[3] !in 0..255) return null

        val index = octets[2] * 256 + octets[3]
        return if (index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) index else null
    }

    /**
     * The lowest address none of [taken] holds. Reusing a freed address keeps the range from
     * running out on a tenant that enrols and retires devices repeatedly.
     */
    fun nextFreeIndex(taken: Collection<String>): Int {
        val used = taken.mapNotNull { deviceIndex(it) }.toSet()

        for (index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) {
            if (index !in used) return index
        }

        throw IllegalStateException("every address in $NETWORK is taken")
    }
}
