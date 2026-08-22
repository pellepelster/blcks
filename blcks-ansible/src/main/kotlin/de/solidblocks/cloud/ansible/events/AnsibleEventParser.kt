package de.solidblocks.cloud.ansible.events

import kotlinx.serialization.json.Json

object AnsibleEventParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            classDiscriminator = "event"
            // ansible-core hands the callback ignore_errors=None in some code
            // paths; a json null falls back to the field default instead of failing
            coerceInputValues = true
        }

    fun parse(body: String): AnsibleEventEnvelope = json.decodeFromString(body)
}
