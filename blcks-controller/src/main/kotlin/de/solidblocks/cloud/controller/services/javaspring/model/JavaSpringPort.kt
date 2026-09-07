package de.solidblocks.cloud.controller.services.javaspring.model

/**
 * A port the application listens on and what is spoken on it. [protocol] is `http` or `tcp`, and
 * the update refuses anything else, as it does a [port] outside 1-65535. A request carries exactly
 * one: a service declares one port for now, and the list is what it will grow into.
 */
data class JavaSpringPortRequest(
    val port: Int,
    val protocol: String,
    /** Whether the web server serves this port to the world; a service has one such port or none. */
    val public: Boolean = false,
)

data class JavaSpringPortResponse(
    val port: Int,
    val protocol: String,
    val public: Boolean,
)
