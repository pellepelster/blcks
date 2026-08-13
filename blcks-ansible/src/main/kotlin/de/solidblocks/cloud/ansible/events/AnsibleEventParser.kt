package de.solidblocks.cloud.ansible.events

import kotlinx.serialization.json.Json

/** Deserializes a single JSON body POSTed by the `http_notify` plugin into an [AnsibleEventEnvelope]. */
object AnsibleEventParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            classDiscriminator = "event"
        }

    fun parse(body: String): AnsibleEventEnvelope = json.decodeFromString(body)
}
