package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class JavaServiceRole(
    val id: String,
    val javaVersion: Int? = null,
    val jar: RoleFile? = null,
    val zip: RoleFile? = null,
    val zipBin: String? = null,
    val structuredLogging: Boolean = false,
    val metricsPort: Int? = null,
    val environment: Map<String, String> = emptyMap(),
    val domain: String? = null,
    val port: Int = DEFAULT_PORT,
    val ssl: Boolean = true,
    val acmeEmail: String? = null,
) : TypedRole {
    init {
        require((jar == null) != (zip == null)) { "exactly one of jar and zip must be set" }
        require(zip == null || zipBin != null) { "zip requires zipBin" }
        zipBin?.let {
            require(it.matches(ZIP_BIN)) { "'$it' is not a path below the zip root" }
            require(".." !in it.split("/")) { "'$it' leaves the zip root" }
        }
        environment.forEach { (key, value) ->
            require(key.matches(VARIABLE_NAME)) { "'$key' is not a valid environment variable name" }
            require(!value.contains('\n')) { "the value of '$key' spans lines" }
        }
        domain?.let {
            require(it.matches(DOMAIN)) { "'$it' is not a domain name" }
            require(port in 1..MAX_PORT) { "port $port is outside 1..$MAX_PORT" }
        }
        acmeEmail?.let { require(it.matches(EMAIL)) { "'$it' is not an email address" } }
        metricsPort?.let {
            require(it in 1..MAX_PORT) { "metricsPort $it is outside 1..$MAX_PORT" }
            require(it != port) { "metricsPort $it is the port the application listens on" }
            require(JAVA_TOOL_OPTIONS !in environment) {
                "the environment sets $JAVA_TOOL_OPTIONS, which is what attaches the exporter"
            }
        }
    }

    override val name = "blcks.cloud.java_service"

    override val vars: Map<String, String> =
        buildMap {
            put("java_service_id", id)
            javaVersion?.let { put("java_service_java_version", "$it") }
            zipBin?.let { put("java_service_zip_bin", it) }
            put("java_service_structured_logging", structuredLogging.toString())
            put("java_service_environment", Json.encodeToString(environment))
            put("java_service_domain", domain.orEmpty())
            put("java_service_port", "$port")
            put("java_service_ssl", ssl.toString())
            put("java_service_acme_email", acmeEmail.orEmpty())
            put("java_service_metrics", if (metricsPort != null) METRICS_JMX_EXPORTER else "")
            put("java_service_metrics_port", "${metricsPort ?: DEFAULT_METRICS_PORT}")
        }

    val metricsUrl: String? get() = metricsPort?.let { "http://localhost:$it/metrics" }

    override val files: Map<String, RoleFile> =
        buildMap {
            jar?.let { put("java_service_jar_file", it) }
            zip?.let { put("java_service_zip", it) }
        }

    override val removalVars: Map<String, String> = vars + ("java_service_undeploy" to "true")

    companion object {
        const val DEFAULT_PORT = 8080

        const val MAX_PORT = 65535

        const val DEFAULT_METRICS_PORT = 9404

        const val METRICS_JMX_EXPORTER = "jmx_exporter"

        const val JAVA_TOOL_OPTIONS = "JAVA_TOOL_OPTIONS"

        val VARIABLE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

        private val DOMAIN = Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")

        private val EMAIL = Regex("\\S+@\\S+")

        private val ZIP_BIN = Regex("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*")
    }
}
