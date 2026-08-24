package de.solidblocks.cloud.controller.services.javaspring.model

/** A port the application listens on and what is spoken on it (`http` or `tcp`). */
data class JavaSpringPortRequest(
    val port: Int,
    val protocol: String,
)

data class JavaSpringPortResponse(
    val port: Int,
    val protocol: String,
)
