package de.solidblocks.cloud.controller.services.model

import java.util.UUID

data class ServiceLinkRequest(
    val service: UUID,
    val groups: List<String>,
)

data class ServiceLinkResponse(
    val service: String,
    val groups: List<String>,
)
