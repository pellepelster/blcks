package de.solidblocks.cloud.controller.utils

import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.HttpURLConnection
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

object HttpCheck {
    private val logger = KotlinLogging.logger {}

    val PROBE_TIMEOUT = 5000.milliseconds

    /** The status range that counts as an answer from a healthy application. */
    val OK_STATUS = 200..299

    /**
     * Asks `/` on the forwarded [localPort] and answers whether the status is in [OK_STATUS]. A
     * status outside that range - a 503 from an application that took itself out of service, a 500
     * from one that cannot serve - reads as unhealthy, because the console shows this result as the
     * health of the application and not as the liveness of its process.
     */
    fun checkLocal(localPort: Int): Boolean {
        val connection = URI("http://localhost:$localPort/").toURL().openConnection() as HttpURLConnection

        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = PROBE_TIMEOUT.inWholeMilliseconds.toInt()
            connection.readTimeout = PROBE_TIMEOUT.inWholeMilliseconds.toInt()

            val responseCode = connection.responseCode

            if (responseCode !in OK_STATUS) {
                logger.debug { "the forwarded port $localPort answered http $responseCode" }
            }

            responseCode in OK_STATUS
        } catch (e: Exception) {
            logger.debug(e) { "nothing answered http on the forwarded port $localPort" }
            false
        } finally {
            connection.disconnect()
        }
    }
}
