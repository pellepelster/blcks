package de.solidblocks.caddy.model

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

/** Typed subset of the Caddy JSON config structure (https://caddyserver.com/docs/json). */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyConfig(
    val admin: CaddyAdmin? = null,
    /** Sibling of [apps], not part of it: it is pushed to `/config/logging`, not `/config/apps`. */
    val logging: CaddyLogging? = null,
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

/** Certificate issuer, discriminated by `module`; the ACME issuer registers with the CA under [email]. */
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
    val errors: CaddyErrorRoutes? = null,
    /**
     * Presence of this object is what enables access logging for the server; an empty
     * one is enough, and is what the caddyfile `log` directive adapts to.
     */
    val logs: CaddyServerLogs? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyServerLogs(
    @JsonProperty("default_logger_name")
    val defaultLoggerName: String? = null,
    /** Host name to logger names; caddy takes an array per host since 2.9. */
    @JsonProperty("logger_names")
    val loggerNames: Map<String, List<String>>? = null,
    @JsonProperty("skip_hosts")
    val skipHosts: List<String>? = null,
    @JsonProperty("skip_unmapped_hosts")
    val skipUnmappedHosts: Boolean? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyErrorRoutes(
    val routes: List<CaddyRoute> = emptyList(),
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
    /** The request's protocol, one of `http`, `https` or `grpc`; a single value, not a list. */
    val protocol: String? = null,
    /** CEL expression, e.g. `{http.error.status_code} in [502, 503, 504]` in error routes. */
    val expression: String? = null,
)

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "handler")
@JsonSubTypes(
    JsonSubTypes.Type(CaddyStaticResponse::class, name = "static_response"),
    JsonSubTypes.Type(CaddyError::class, name = "error"),
    JsonSubTypes.Type(CaddyFileServer::class, name = "file_server"),
    JsonSubTypes.Type(CaddyReverseProxy::class, name = "reverse_proxy"),
    JsonSubTypes.Type(CaddySubroute::class, name = "subroute"),
    JsonSubTypes.Type(CaddyRewrite::class, name = "rewrite"),
    JsonSubTypes.Type(CaddyLogAppend::class, name = "log_append"),
    JsonSubTypes.Type(CaddyHeaders::class, name = "headers"),
)
sealed class CaddyHandler

/**
 * Adds one field to the access log record of the request passing through it. It is a
 * passthrough, so it belongs in front of the handler actually answering the request,
 * and one instance is needed per field.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogAppend(
    val key: String,
    val value: String,
) : CaddyHandler()

/**
 * Changes the headers of the request, of the response, or of both. It is a passthrough, so it
 * belongs in front of the handler that answers the request.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyHeaders(
    val request: CaddyHeaderOps? = null,
    val response: CaddyHeaderOps? = null,
) : CaddyHandler()

/**
 * The operations on one set of headers. [set] replaces a header, [delete] removes it.
 *
 * Set [deferred] for a response that another handler writes, for example a proxied one. Without
 * it the operations run when this handler runs, which is before the reverse proxy copies the
 * headers of the upstream - the upstream then adds its own value to the one set here, and the
 * response carries the header twice. A deferred operation runs when the response is written, so
 * [set] replaces what the upstream sent.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyHeaderOps(
    val set: Map<String, List<String>>? = null,
    val delete: List<String>? = null,
    val deferred: Boolean? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyStaticResponse(
    @JsonProperty("status_code")
    val statusCode: Int? = null,
    val body: String? = null,
    val headers: Map<String, List<String>>? = null,
) : CaddyHandler()

/**
 * Answers with an error of [statusCode], which the error routes of the server then handle - unlike
 * a static response, which is written as it is. [error] is the message the error carries.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyError(
    @JsonProperty("status_code")
    val statusCode: Int,
    val error: String? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyFileServer(
    val root: String? = null,
    @JsonProperty("index_names")
    val indexNames: List<String>? = null,
    @JsonProperty("status_code")
    val statusCode: Int? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyReverseProxy(
    val upstreams: List<CaddyUpstream> = emptyList(),
    @JsonProperty("health_checks")
    val healthChecks: CaddyHealthChecks? = null,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyHealthChecks(
    val active: CaddyActiveHealthCheck? = null,
)

/**
 * Out-of-band upstream probe: an upstream failing the check is marked unhealthy
 * and requests fail fast (502) instead of dialing a dead backend.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyActiveHealthCheck(
    val uri: String? = null,
    /** Probe port when the health endpoint is not on the upstream's dial port. */
    val port: Int? = null,
    /** Duration strings, e.g. `10s`. */
    val interval: String? = null,
    val timeout: String? = null,
    @JsonProperty("expect_status")
    val expectStatus: Int? = null,
)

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

/**
 * Top-level `logging` config (https://caddyserver.com/docs/json/logging/). Caddy always
 * has a log named `default`; naming it here customizes it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogging(
    val logs: Map<String, CaddyLog> = emptyMap(),
)

/**
 * One log sink. [include] and [exclude] select by logger namespace, e.g. `http.log.access`
 * for all access logs - a message reaching two logs is written twice, so the log taking
 * the access records and the `default` log have to agree on who takes them.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLog(
    val writer: CaddyLogWriter? = null,
    val encoder: CaddyLogEncoder? = null,
    val level: String? = null,
    val include: List<String>? = null,
    val exclude: List<String>? = null,
)

/**
 * Log output, discriminated by [output] (`file`, `stdout`, `stderr`, …). The roll settings
 * only apply to `file`, which is the only output this build emits.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogWriter(
    val output: String,
    val filename: String? = null,
    val roll: Boolean? = null,
    @JsonProperty("roll_size_mb")
    val rollSizeMb: Int? = null,
    @JsonProperty("roll_keep")
    val rollKeep: Int? = null,
    @JsonProperty("roll_keep_days")
    val rollKeepDays: Int? = null,
)

/**
 * Log format, discriminated by [format]. The `filter` format rewrites individual fields
 * before handing the record to the encoder it [wrap]s.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogEncoder(
    val format: String,
    val wrap: CaddyLogEncoder? = null,
    /** Field path (e.g. `request>remote_ip`) to the filter applied to it. */
    val fields: Map<String, CaddyLogFieldFilter>? = null,
)

/** A single field filter, discriminated by [filter] (`ip_mask`, `query`, `delete`, …). */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogFieldFilter(
    val filter: String,
    @JsonProperty("ipv4_cidr")
    val ipv4Cidr: Int? = null,
    @JsonProperty("ipv6_cidr")
    val ipv6Cidr: Int? = null,
    val actions: List<CaddyLogFilterAction>? = null,
)

/** An operation of the `query` and `cookie` filters on one parameter. */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogFilterAction(
    val type: String,
    val parameter: String? = null,
    val value: String? = null,
)
