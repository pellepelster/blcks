package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class TcpForwarding(
    val value: String,
) {
    NONE("no"),

    LOCAL("local"),
    ;

    override fun toString() = value
}

data class SshdRole(
    val extraAllowUsers: List<String> = emptyList(),
    val tcpForwarding: TcpForwarding = TcpForwarding.NONE,
) : TypedRole {
    override val name = "blcks.cloud.sshd"

    override val vars: Map<String, String> =
        mapOf(
            "sshd_allow_users_extra" to Json.encodeToString(extraAllowUsers.sorted()),
            "sshd_allow_tcp_forwarding" to tcpForwarding.value,
        )
}
