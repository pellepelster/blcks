package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class JavaServiceRole(
    val id: String,
    val javaVersion: Int? = null,
    /** Standalone (fat) jar, started with `java -jar`. */
    val jar: RoleFile? = null,
    /** Application archive extracted below /opt/<id>, started via [zipBin]. */
    val zip: RoleFile? = null,
    /** Start script inside [zip], relative to its root (e.g. `dist/bin/my-service`). */
    val zipBin: String? = null,
    /** Configure the application to write its console log as ECS json instead of plain text. */
    val structuredLogging: Boolean = false,
    /**
     * Port the Prometheus JMX exporter answers the readings of the java virtual machine on - heap,
     * garbage collection, threads and classes - or null to attach no exporter at all.
     *
     * The exporter runs inside the application as a javaagent and listens on the loopback, because
     * the only reader is the shipper on the same machine. [metricsUrl] is what to give the shipper.
     */
    val metricsPort: Int? = null,
    /**
     * Environment variables the application starts with: what the tenant declared for the
     * service, and what a link to another service hands over. Every name must match
     * [VARIABLE_NAME], and no value may span lines.
     */
    val environment: Map<String, String> = emptyMap(),
    /**
     * The domain caddy answers for in front of the application, fully qualified; null serves no
     * domain, and takes a site the machine still carries away again.
     */
    val domain: String? = null,
    /** The port the application listens on, which caddy forwards to. */
    val port: Int = DEFAULT_PORT,
    /** Get a certificate for [domain] and serve it with TLS; false serves plain http. */
    val ssl: Boolean = true,
    /** The ACME account the certificate is issued to; null gets one without a contact address. */
    val acmeEmail: String? = null,
) : TypedRole {
    init {
        require((jar == null) != (zip == null)) { "exactly one of jar and zip must be set" }
        require(zip == null || zipBin != null) { "zip requires zipBin" }
        // the unit's ExecStart takes the start script unchanged, so it must name one file
        // below /opt/<id>: a leading slash or a '..' leaves the directory, and a space or a
        // '%' becomes a further argument or a systemd specifier. The role checks this too,
        // but failing here is failing before a machine was touched
        zipBin?.let {
            require(it.matches(ZIP_BIN)) { "'$it' is not a path below the zip root" }
            require(".." !in it.split("/")) { "'$it' leaves the zip root" }
        }
        // an environment file is one name=value per line; the role checks this too, but
        // failing here is failing before a machine was touched
        environment.forEach { (key, value) ->
            require(key.matches(VARIABLE_NAME)) { "'$key' is not a valid environment variable name" }
            require(!value.contains('\n')) { "the value of '$key' spans lines" }
        }
        // a caddy site block takes the domain literally, so a value that is not a hostname would
        // be read as caddy syntax; the role checks this too, but failing here is failing before a
        // machine was touched
        domain?.let {
            require(it.matches(DOMAIN)) { "'$it' is not a domain name" }
            require(port in 1..MAX_PORT) { "port $port is outside 1..$MAX_PORT" }
        }
        acmeEmail?.let { require(it.matches(EMAIL)) { "'$it' is not an email address" } }
        metricsPort?.let {
            require(it in 1..MAX_PORT) { "metricsPort $it is outside 1..$MAX_PORT" }
            // both listen on this machine, and the second one to bind would not come up
            require(it != port) { "metricsPort $it is the port the application listens on" }
            // the role attaches the agent through this variable, so a second line of that name
            // would decide which of the two systemd keeps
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
            // always stated, not only when on: the role writes the properties file either way,
            // so turning the switch off takes the property away rather than leaving it behind
            put("java_service_structured_logging", structuredLogging.toString())
            // same rule: stated empty rather than left out, so a variable taken out of a link
            // is taken off the machine. Role variables are strings, so the map crosses as JSON.
            put("java_service_environment", Json.encodeToString(environment))
            // same rule again: stated empty rather than left out, so a service that loses its
            // domain loses the site on the machine with it
            put("java_service_domain", domain.orEmpty())
            put("java_service_port", "$port")
            put("java_service_ssl", ssl.toString())
            put("java_service_acme_email", acmeEmail.orEmpty())
            // same rule once more: stated empty rather than left out, so a service that stops
            // exporting has the agent taken off the machine rather than left behind. The port is
            // stated either way, because the role reads it only when the first says to.
            put("java_service_metrics", if (metricsPort != null) METRICS_JMX_EXPORTER else "")
            put("java_service_metrics_port", "${metricsPort ?: DEFAULT_METRICS_PORT}")
        }

    /**
     * Where a scraper reads the readings of the java virtual machine, or null when no exporter
     * runs. Loopback, because that is where the exporter listens.
     */
    val metricsUrl: String? get() = metricsPort?.let { "http://localhost:$it/metrics" }

    override val files: Map<String, RoleFile> =
        buildMap {
            jar?.let { put("java_service_jar_file", it) }
            zip?.let { put("java_service_zip", it) }
        }

    /**
     * The same role told the service must be absent: it stops and disables the unit, takes the
     * caddy site away, and keeps the application, its configuration and its account, so a later
     * deploy starts from what is there.
     *
     * The artifact goes with the switch: a caller reconciling toward absent holds none, and the
     * role's undeploy path reads neither jar nor zip.
     */
    override val removalVars: Map<String, String> = vars + ("java_service_undeploy" to "true")

    companion object {
        /** What a spring boot application listens on unless it was told otherwise. */
        const val DEFAULT_PORT = 8080

        const val MAX_PORT = 65535

        /** What the JMX exporter answers on unless the caller names another port. */
        const val DEFAULT_METRICS_PORT = 9404

        /** The one exporter this role knows, and the value the role reads it under. */
        const val METRICS_JMX_EXPORTER = "jmx_exporter"

        /** What the role attaches the agent with, so the caller must not set it. */
        const val JAVA_TOOL_OPTIONS = "JAVA_TOOL_OPTIONS"

        /**
         * The name an environment file line can carry; the same rule the role asserts on the
         * machine. Public, so a caller can refuse a name before a deployment is planned.
         */
        val VARIABLE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

        private val DOMAIN = Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")

        private val EMAIL = Regex("\\S+@\\S+")

        /** A relative path: names of letters, digits, dot, underscore and dash, separated by `/`. */
        private val ZIP_BIN = Regex("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*")
    }
}
