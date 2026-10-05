package de.solidblocks.cloud.controller.services.javaspring.model

data class JavaSpringPortRequest(
    val port: Int,
    val protocol: String,
    val public: Boolean = false,
)

data class JavaSpringPortResponse(
    val port: Int,
    val protocol: String,
    val public: Boolean,
)
