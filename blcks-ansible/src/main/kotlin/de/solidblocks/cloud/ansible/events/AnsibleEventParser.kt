package de.solidblocks.cloud.ansible.events

import kotlinx.serialization.json.Json

object AnsibleEventParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            classDiscriminator = "event"
            coerceInputValues = true
        }

    fun parse(body: String): AnsibleEventEnvelope = json.decodeFromString(body)
}
