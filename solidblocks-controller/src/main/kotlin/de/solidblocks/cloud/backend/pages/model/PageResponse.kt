package de.solidblocks.cloud.backend.pages.model

import com.fasterxml.jackson.annotation.JsonAnyGetter
import com.fasterxml.jackson.annotation.JsonAnySetter
import de.solidblocks.cloud.backend.model.ResourceReferenceResponse
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/**
 * The pages-specific service representation: the promoted service attributes,
 * the publish coordinates and the connected [domains] as typed references, with
 * the remaining stored configuration spread into the body as additional
 * properties — the flat shape the generic editor populates its form from.
 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class PageResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: String,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    /** The domains connected to this page (the domain side owns the connection). */
    val domains: List<ResourceReferenceResponse>,
    /** S3 bucket the page's files are uploaded to. */
    val bucket: String,
    /** S3 endpoint to upload them through. */
    val s3Endpoint: String,
    /** SigV4 access key id for uploads to [bucket]. */
    val accessKey: String,
    /** SigV4 secret key for uploads to [bucket]. */
    val secretKey: String,
    /** Address the page is served under. */
    val url: String,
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
