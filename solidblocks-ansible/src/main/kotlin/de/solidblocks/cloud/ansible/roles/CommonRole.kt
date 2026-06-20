package de.solidblocks.cloud.ansible.roles

class CommonRole : BlcksRole {
    override val role = "blcks.cloud.common"
    override val vars: Map<String, String> = emptyMap()
}