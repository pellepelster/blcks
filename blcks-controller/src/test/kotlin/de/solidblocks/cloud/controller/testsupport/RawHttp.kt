package de.solidblocks.cloud.controller.testsupport

import java.io.BufferedReader
import java.net.Socket

/**
 * A GET over a raw socket, returning the response head and body as one string.
 *
 * An http client would resolve [host] and connect there, while the point here is to connect to
 * [address] and route by `Host`, which is what the server under test picks its site from.
 * `Connection: close` lets the read end at eof rather than parse a length.
 */
fun rawHttpGet(
    address: String,
    port: Int,
    host: String,
    path: String,
    headers: Map<String, String> = emptyMap(),
): String =
    Socket(address, port).use { socket ->
        val head =
            buildString {
                append("GET $path HTTP/1.1\r\n")
                append("Host: $host\r\n")
                headers
                    .filterKeys { !it.equals("host", ignoreCase = true) }
                    .forEach { (name, value) -> append("$name: $value\r\n") }
                append("Connection: close\r\n\r\n")
            }

        socket.getOutputStream().write(head.toByteArray())
        socket.getInputStream().bufferedReader().use(BufferedReader::readText)
    }
