package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/**
 * The response body is the flat configuration of a service: [id], [name], [type], [status] and
 * [health] are promoted attributes, all remaining attributes are the stored [configuration].
 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class ServiceResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: String,
    val health: String,
    val created: Instant,
    val updated: Instant?,
) {
    @get:JsonAnyGetter
    @get:Schema(hidden = true)
    val configuration: MutableMap<String, Any> = mutableMapOf()

    @JsonAnySetter
    fun set(
        key: String,
        value: Any,
    ) {
        configuration[key] = value
    }
}
