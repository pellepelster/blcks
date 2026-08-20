package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class PageResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val domains: List<NamedResourceReferenceResponse>,
    val bucket: String,
    val s3Endpoint: String,
    val accessKey: String,
    val secretKey: String,
    val endpoints: List<String>,
)
