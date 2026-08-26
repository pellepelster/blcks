package de.solidblocks.base

import java.net.DatagramSocket
import java.net.InetAddress

/**
 * The address of the system's primary network interface: connecting a UDP socket
 * sends no packets but selects the interface the default route would use. Falls
 * back to the local host address when there is no route at all.
 *
 * This is the host as another machine sees it, which is what a loopback address
 * never is - see `VictoriaLogsProperties.effectiveIngestUrl`.
 */
fun primaryIpAddress(): String =
    runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            socket.localAddress.hostAddress
        }
    }.getOrElse { InetAddress.getLocalHost().hostAddress }
