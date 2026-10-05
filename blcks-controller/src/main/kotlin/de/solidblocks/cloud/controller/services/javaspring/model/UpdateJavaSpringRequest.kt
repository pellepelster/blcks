package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.controller.services.model.ServiceLinkRequest

data class UpdateJavaSpringRequest(
    val artifact: String?,
    val ports: List<JavaSpringPortRequest>?,
    val structuredLogging: Boolean?,
    val metrics: String?,
    val environment: Map<String, String>?,
    val links: List<ServiceLinkRequest>?,
)
