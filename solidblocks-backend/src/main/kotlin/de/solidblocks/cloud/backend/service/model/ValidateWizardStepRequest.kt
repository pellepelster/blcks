package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import io.swagger.v3.oas.annotations.media.Schema

/**
 * The request body is the flat configuration of a single create-wizard step: [type] (the selected
 * service type) and [stepId] are promoted attributes, all remaining attributes are the step's page
 * inputs collected into [attributes].
 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class ValidateWizardStepRequest(
    val type: String,
    val stepId: String,
) {
    @get:JsonAnyGetter
    @get:Schema(hidden = true)
    val attributes: MutableMap<String, Any> = mutableMapOf()

    @JsonAnySetter
    fun set(
        key: String,
        value: Any,
    ) {
        attributes[key] = value
    }
}
