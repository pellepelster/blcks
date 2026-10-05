package de.solidblocks.caddy.model

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyConfig(
    val admin: CaddyAdmin? = null,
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
    val logs: CaddyServerLogs? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyServerLogs(
    @JsonProperty("default_logger_name")
    val defaultLoggerName: String? = null,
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
    val protocol: String? = null,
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

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogAppend(
    val key: String,
    val value: String,
) : CaddyHandler()

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyHeaders(
    val request: CaddyHeaderOps? = null,
    val response: CaddyHeaderOps? = null,
) : CaddyHandler()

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

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyActiveHealthCheck(
    val uri: String? = null,
    val port: Int? = null,
    val interval: String? = null,
    val timeout: String? = null,
    @JsonProperty("expect_status")
    val expectStatus: Int? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyUpstream(
    val dial: String,
)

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

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogging(
    val logs: Map<String, CaddyLog> = emptyMap(),
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLog(
    val writer: CaddyLogWriter? = null,
    val encoder: CaddyLogEncoder? = null,
    val level: String? = null,
    val include: List<String>? = null,
    val exclude: List<String>? = null,
)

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

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogEncoder(
    val format: String,
    val wrap: CaddyLogEncoder? = null,
    val fields: Map<String, CaddyLogFieldFilter>? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogFieldFilter(
    val filter: String,
    @JsonProperty("ipv4_cidr")
    val ipv4Cidr: Int? = null,
    @JsonProperty("ipv6_cidr")
    val ipv6Cidr: Int? = null,
    val actions: List<CaddyLogFilterAction>? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class CaddyLogFilterAction(
    val type: String,
    val parameter: String? = null,
    val value: String? = null,
)
