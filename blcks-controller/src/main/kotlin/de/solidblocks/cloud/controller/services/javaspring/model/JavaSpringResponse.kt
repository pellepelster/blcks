package de.solidblocks.cloud.controller.services.javaspring.model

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
    /**
     * Id of the jar generation the service is set to run, or null while none is selected.
     * A flat configuration attribute, which is how the generic editor populates its form.
     */
    val artifact: String?,
    /** The ports the application listens on; a flat configuration attribute like [artifact]. */
    val ports: List<JavaSpringPortResponse>,
    /**
     * Whether the application is set to write its log as ECS json; a flat configuration
     * attribute like [artifact].
     */
    val structuredLogging: Boolean,
)
