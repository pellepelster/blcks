package de.solidblocks.cloud.backend.info

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener

/**
 * The revision this controller was built from: the short commit hash, or the `VERSION` the build was
 * given. [DEV] when the classes did not come from a stamped jar - an IDE build, `bootRun`, or a
 * test.
 *
 * @property version the revision, never blank. Public: `/api/v1/info` answers it unauthenticated.
 */
data class ControllerVersion(
    val version: String,
) {
    /**
     * States the revision in the log of every start. A deployed environment runs the image tagged
     * `latest`, so the log is the only place that says which revision the container actually holds.
     */
    @EventListener(ApplicationReadyEvent::class)
    fun logVersion() {
        logger.info { "controller version $version" }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        /** What an unstamped build reports. Also the default of the gradle property that stamps. */
        const val DEV = "dev"

        /**
         * Reads the version the build stamped into `Implementation-Version` (see the module's
         * `build.gradle.kts`), and falls back to [DEV] when there is no manifest to read - the
         * classes then came from a directory rather than from a jar.
         *
         * The manifest read resolves against the jar this class came from, so the class has to stay
         * in blcks-controller: one in another module would read that module's manifest. Under the
         * spring boot launcher (`bootJar`, `bootRun`) the application classes are not loaded from
         * the jar itself either, so that packaging reports [DEV] as well.
         */
        fun fromManifest() = ControllerVersion(ControllerVersion::class.java.`package`?.implementationVersion ?: DEV)
    }
}
