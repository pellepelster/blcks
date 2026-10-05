package de.solidblocks.cloud.backend.info

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener

data class ControllerVersion(
    val version: String,
) {
    @EventListener(ApplicationReadyEvent::class)
    fun logVersion() {
        logger.info { "controller version $version" }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        const val DEV = "dev"

        fun fromManifest() = ControllerVersion(ControllerVersion::class.java.`package`?.implementationVersion ?: DEV)
    }
}
