package de.solidblocks.cloud.controller.service.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import io.swagger.v3.oas.annotations.media.Schema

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
