package de.solidblocks.cloud.ansible.kotest

import io.kotest.matchers.Matcher
import io.kotest.matchers.MatcherResult
import io.kotest.matchers.should
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Kotest matcher: a TCP [port] on the receiver host accepts a connection within [timeout]. */
fun shouldBeListeningOn(
    port: Int,
    timeout: Duration = 3.seconds,
): Matcher<String> =
    Matcher { host ->
        val open =
            try {
                Socket().use { it.connect(InetSocketAddress(host, port), timeout.inWholeMilliseconds.toInt()) }
                true
            } catch (_: IOException) {
                false
            }
        MatcherResult(
            open,
            { "expected $host:$port to be open but could not connect within $timeout" },
            { "expected $host:$port not to be open" },
        )
    }

infix fun String.isListeningOn(port: Int) {
    this should shouldBeListeningOn(port)
}
