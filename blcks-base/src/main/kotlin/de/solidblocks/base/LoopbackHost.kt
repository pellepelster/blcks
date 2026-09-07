package de.solidblocks.base

import java.net.InetAddress
import java.net.URI

/**
 * Whether the host names this machine: `localhost` by name, or a literal in 127.0.0.0/8 or ::1. A
 * literal is decided without a lookup, and any other hostname is left alone rather than resolved,
 * because this runs while the application starts and must not make a dns query.
 */
fun String.isLoopbackHost(): Boolean {
    if (equals("localhost", ignoreCase = true)) return true

    val literal = removeSurrounding("[", "]")
    if (!literal.matches(IP_LITERAL)) return false

    return runCatching { InetAddress.getByName(literal).isLoopbackAddress }.getOrDefault(false)
}

/**
 * The url with its host swapped for [primaryIpAddress] when it points at loopback, unchanged
 * otherwise. An unparseable or hostless url is returned as it is.
 *
 * A machine handed the controller's address needs this: a loopback url names the controller's own
 * machine, so the machine given it would talk to itself.
 */
fun String.replaceLoopbackUrlHost(): String =
    runCatching {
        val uri = URI(this)
        val host = uri.host ?: return this
        if (!host.isLoopbackHost()) return this

        URI(uri.scheme, uri.userInfo, primaryIpAddress(), uri.port, uri.path, uri.query, uri.fragment).toString()
    }.getOrDefault(this)

/**
 * The same replacement for an authority, a host with an optional port, which is how
 * `solidblocks.addresses.base-address` carries it. The port survives.
 */
fun String.replaceLoopbackAuthority(): String {
    val (host, port) = splitAuthority()
    if (!host.isLoopbackHost()) return this

    // an ipv6 replacement needs its brackets back before a port can follow it
    val address = primaryIpAddress().let { if (it.contains(':')) "[$it]" else it }

    return if (port == null) address else "$address:$port"
}

/** An ip literal, which resolves without asking a name server: dotted quad or ipv6. */
private val IP_LITERAL = Regex("^[0-9.]+$|^[0-9a-fA-F:]+$")

/**
 * The host and the port of an authority, with a null port when it carries none. A bracketed ipv6
 * literal ends at its bracket; a bare one has more than one colon and therefore no port.
 */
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
