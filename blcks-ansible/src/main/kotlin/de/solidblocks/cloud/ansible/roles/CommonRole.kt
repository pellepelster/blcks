package de.solidblocks.cloud.ansible.roles

class CommonRole : TypedRole {
    override val name = "blcks.cloud.common"
    override val vars: Map<String, String> = emptyMap()
}
