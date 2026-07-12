package de.solidblocks.cloud.ansible.events

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The body POSTed by the `blcks.cloud.http_notify` callback plugin: the
 * caller-supplied metadata that was passed to the run, plus the actual event.
 */
@Serializable
data class AnsibleEventEnvelope(
    val meta: Map<String, String> = emptyMap(),
    val event: AnsibleEvent,
)

/** An event POSTed by the `blcks.cloud.http_notify` callback plugin, keyed on its `event` field. */
@Serializable
sealed class AnsibleEvent {
    @Serializable
    @SerialName("play_start")
    data class PlayStart(
        val play: String,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("task_start")
    data class TaskStart(
        val task: String,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("ok")
    data class Ok(
        val host: String,
        val task: String,
        val changed: Boolean = false,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("failed")
    data class Failed(
        val host: String,
        val task: String,
        @SerialName("ignore_errors") val ignoreErrors: Boolean = false,
        val msg: String? = null,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("skipped")
    data class Skipped(
        val host: String,
        val task: String,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("unreachable")
    data class Unreachable(
        val host: String,
        val task: String,
        val msg: String? = null,
    ) : AnsibleEvent()

    @Serializable
    @SerialName("stats")
    data class Stats(
        val hosts: Map<String, HostStats>,
    ) : AnsibleEvent()
}

@Serializable
data class HostStats(
    val ok: Int = 0,
    val changed: Int = 0,
    val failures: Int = 0,
    val unreachable: Int = 0,
    val skipped: Int = 0,
    val rescued: Int = 0,
    val ignored: Int = 0,
)
