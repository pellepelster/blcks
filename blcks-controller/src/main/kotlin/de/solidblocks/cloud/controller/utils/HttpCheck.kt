package de.solidblocks.cloud.controller.utils

import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.HttpURLConnection
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

object HttpCheck {
    private val logger = KotlinLogging.logger {}

    val PROBE_TIMEOUT = 5000.milliseconds

    fun checkLocal(localPort: Int): Boolean {
        val connection = URI("http://localhost:$localPort/").toURL().openConnection() as HttpURLConnection

        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = PROBE_TIMEOUT.inWholeMilliseconds.toInt()
            connection.readTimeout = PROBE_TIMEOUT.inWholeMilliseconds.toInt()
            connection.responseCode > 0
        } catch (e: Exception) {
            logger.debug(e) { "nothing answered http on the forwarded port $localPort" }
            false
        } finally {
            connection.disconnect()
        }
    }
}
