package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import io.swagger.v3.oas.annotations.media.Schema

/**
 * The response body is the flat configuration of a service: [id], [name], [type] and the [links] to
 * other services are promoted attributes, all remaining attributes are the stored [configuration].
 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class ServiceResponse(
    val id: String,
    val name: String,
    val type: String,
    val version: Int,
    val links: List<ServiceReferenceResponse> = emptyList(),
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
