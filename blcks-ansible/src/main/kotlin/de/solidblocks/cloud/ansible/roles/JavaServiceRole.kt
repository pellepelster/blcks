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
    /** Environment variables the application starts with; what a link to another service hands over. */
    val environment: Map<String, String> = emptyMap(),
) : TypedRole {
    init {
        require((jar == null) != (zip == null)) { "exactly one of jar and zip must be set" }
        require(zip == null || zipBin != null) { "zip requires zipBin" }
        // an environment file is one name=value per line; the role checks this too, but
        // failing here is failing before a machine was touched
        environment.forEach { (key, value) ->
            require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "'$key' is not a valid environment variable name" }
            require(!value.contains('\n')) { "the value of '$key' spans lines" }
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
        }

    override val files: Map<String, RoleFile> =
        buildMap {
            jar?.let { put("java_service_jar_file", it) }
            zip?.let { put("java_service_zip", it) }
        }
}
