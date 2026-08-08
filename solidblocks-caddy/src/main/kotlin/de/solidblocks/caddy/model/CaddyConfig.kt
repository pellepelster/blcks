package de.solidblocks.caddy.model

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * Typed subset of the Caddy JSON config structure (https://caddyserver.com/docs/json).
 * Null fields are omitted on serialization, so the emitted JSON stays minimal.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyConfig(
    val admin: CaddyAdmin? = null,
    val apps: CaddyApps? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyAdmin(
    val listen: String? = null,
    val origins: List<String>? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyApps(
    val http: CaddyHttpApp? = null,
    val tls: CaddyTlsApp? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyTlsApp(
    val automation: CaddyTlsAutomation? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyTlsAutomation(
    val policies: List<CaddyTlsPolicy> = emptyList(),
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyTlsPolicy(
    val issuers: List<CaddyIssuer> = emptyList(),
)

/**
 * Certificate issuer; caddy discriminates by the `module` property, and the ACME
 * issuer takes the address it registers with the CA under.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyIssuer(
    val module: String = "acme",
    val email: String? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyHttpApp(
    val servers: Map<String, CaddyServer> = emptyMap(),
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyServer(
    val listen: List<String> = emptyList(),
    val routes: List<CaddyRoute> = emptyList(),
    @JsonProperty("automatic_https")
    val automaticHttps: CaddyAutomaticHttps? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyAutomaticHttps(
    val disable: Boolean? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyRoute(
    val match: List<CaddyMatch>? = null,
    val handle: List<CaddyHandler> = emptyList(),
    val terminal: Boolean? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyMatch(
    val host: List<String>? = null,
    val path: List<String>? = null,
)

/**
 * An HTTP handler within a route; Caddy discriminates handlers by the `handler`
 * property (e.g. `"handler": "file_server"`).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "handler")
@JsonSubTypes(
    JsonSubTypes.Type(CaddyStaticResponse::class, name = "static_response"),
    JsonSubTypes.Type(CaddyFileServer::class, name = "file_server"),
    JsonSubTypes.Type(CaddyReverseProxy::class, name = "reverse_proxy"),
    JsonSubTypes.Type(CaddySubroute::class, name = "subroute"),
    JsonSubTypes.Type(CaddyRewrite::class, name = "rewrite"),
)
sealed class CaddyHandler

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyStaticResponse(
    @JsonProperty("status_code")
    val statusCode: Int? = null,
    val body: String? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyFileServer(
    val root: String? = null,
    @JsonProperty("index_names")
    val indexNames: List<String>? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyReverseProxy(
    val upstreams: List<CaddyUpstream> = emptyList(),
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyUpstream(
    val dial: String,
)

/**
 * Rewrites the request before it reaches the following handlers; [uri] may use
 * caddy placeholders, e.g. `/s3{http.request.uri}` to prefix the original uri.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyRewrite(
    val uri: String? = null,
    @JsonProperty("strip_path_prefix")
    val stripPathPrefix: String? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddySubroute(
    val routes: List<CaddyRoute> = emptyList(),
) : CaddyHandler()
