package de.solidblocks.cloud.backend.javaspring.model

import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class JavaSpringResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
)
