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
     * Asks `/` on the forwarded [localPort] and answers whether the status is in [OK_STATUS].
     * Anything else reads as unhealthy, because the console shows this as the health of the
     * application rather than the liveness of its process.
     *
     * A redirect is one of those answers: it is not followed, and it is not healthy. See the
     * note on [HttpURLConnection.setInstanceFollowRedirects] below.
     */
    fun checkLocal(localPort: Int): Boolean {
        val connection = URI("http://localhost:$localPort/").toURL().openConnection() as HttpURLConnection

        return try {
            connection.requestMethod = "GET"
            // The application is the tenant's, so where it points is not a place this asks. A
            // followed redirect would make the controller fetch whatever address the answer
            // named - an address on the machine, or one the controller itself can reach - and
            // read a status from there as the health of the application. The redirect is the
            // answer, and it is not in [OK_STATUS].
            connection.instanceFollowRedirects = false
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
