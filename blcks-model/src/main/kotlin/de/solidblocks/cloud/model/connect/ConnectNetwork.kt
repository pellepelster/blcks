package de.solidblocks.cloud.model.connect

object ConnectNetwork {
    const val NETWORK = "10.190.0.0/16"

    const val SERVER_ADDRESS = "10.190.0.1"

    const val SERVER_INTERFACE_ADDRESS = "$SERVER_ADDRESS/16"

    const val LISTEN_PORT = 51820

    private const val FIRST_OCTET = 10
    private const val SECOND_OCTET = 190

    const val FIRST_DEVICE_INDEX = 2

    const val LAST_DEVICE_INDEX = 65534

    fun deviceAddress(index: Int): String {
        require(index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) {
            "device index $index is outside $FIRST_DEVICE_INDEX..$LAST_DEVICE_INDEX"
        }
        return "$FIRST_OCTET.$SECOND_OCTET.${index / 256}.${index % 256}"
    }

    fun deviceIndex(address: String): Int? {
        val octets = address.split(".").mapNotNull { it.toIntOrNull() }
        if (octets.size != 4) return null
        if (octets[0] != FIRST_OCTET || octets[1] != SECOND_OCTET) return null
        if (octets[2] !in 0..255 || octets[3] !in 0..255) return null

        val index = octets[2] * 256 + octets[3]
        return if (index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) index else null
    }

    fun nextFreeIndex(taken: Collection<String>): Int {
        val used = taken.mapNotNull { deviceIndex(it) }.toSet()

        for (index in FIRST_DEVICE_INDEX..LAST_DEVICE_INDEX) {
            if (index !in used) return index
        }

        throw IllegalStateException("every address in $NETWORK is taken")
    }
}
