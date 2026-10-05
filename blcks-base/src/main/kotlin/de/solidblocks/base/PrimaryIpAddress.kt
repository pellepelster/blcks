package de.solidblocks.base

import java.net.DatagramSocket
import java.net.InetAddress

fun primaryIpAddress(): String =
    runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            socket.localAddress.hostAddress
        }
    }.getOrElse { InetAddress.getLocalHost().hostAddress }
