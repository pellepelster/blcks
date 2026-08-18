package de.solidblocks.cloud.backend.pages.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import io.swagger.v3.oas.annotations.media.Schema

/**
 * The request body is the flat configuration produced by the pages editor, collected into
 * [configuration]. The page name is immutable - it is set on create only and not part of the
 * update contract.
 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
class UpdatePageRequest {
    @get:JsonAnyGetter
    @get:Schema(hidden = true)
    val configuration: MutableMap<String, Any> = mutableMapOf()

    @JsonAnySetter
    fun set(
        key: String,
        value: Any,
    ) {
        // a stray "name" must not leak into the stored configuration
        if (key == "name") {
            return
        }
        configuration[key] = value
    }
}
