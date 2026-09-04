package de.solidblocks.cloud.controller.services.javaspring.model

/** A port the application listens on and what is spoken on it (`http` or `tcp`). */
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
