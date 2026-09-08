package de.solidblocks.base

import java.net.DatagramSocket
import java.net.InetAddress

/**
 * The address of the system's primary network interface. Connecting a UDP socket sends no packets
 * but selects the interface the default route would use; without a route it falls back to the local
 * host address.
 *
 * This is the host as another machine sees it, which a loopback address never is - see
 * `VictoriaLogsProperties.effectiveIngestUrl`.
 */
fun primaryIpAddress(): String =
    runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            socket.localAddress.hostAddress
        }
    }.getOrElse { InetAddress.getLocalHost().hostAddress }
