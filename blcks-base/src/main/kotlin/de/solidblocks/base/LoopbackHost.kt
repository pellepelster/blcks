package de.solidblocks.base

import java.net.InetAddress
import java.net.URI

fun String.isLoopbackHost(): Boolean {
    if (equals("localhost", ignoreCase = true)) return true

    val literal = removeSurrounding("[", "]")
    if (!literal.matches(IP_LITERAL)) return false

    return runCatching { InetAddress.getByName(literal).isLoopbackAddress }.getOrDefault(false)
}

fun String.replaceLoopbackUrlHost(): String =
    runCatching {
        val uri = URI(this)
        val host = uri.host ?: return this
        if (!host.isLoopbackHost()) return this

        URI(uri.scheme, uri.userInfo, primaryIpAddress(), uri.port, uri.path, uri.query, uri.fragment).toString()
    }.getOrDefault(this)

fun String.replaceLoopbackAuthority(): String {
    val (host, port) = splitAuthority()
    if (!host.isLoopbackHost()) return this

    val address = primaryIpAddress().let { if (it.contains(':')) "[$it]" else it }

    return if (port == null) address else "$address:$port"
}

private val IP_LITERAL = Regex("^[0-9.]+$|^[0-9a-fA-F:]+$")

private fun String.splitAuthority(): Pair<String, String?> {
    if (startsWith("[")) {
        val end = indexOf(']')
        if (end < 0) return this to null

        return substring(0, end + 1) to substring(end + 1).removePrefix(":").ifEmpty { null }
    }

    val colon = indexOf(':')
    if (colon < 0 || indexOf(':', colon + 1) >= 0) return this to null

    return substring(0, colon) to substring(colon + 1).ifEmpty { null }
}
