package de.solidblocks.cloud.ansible.roles

interface TypedRole {
    val name: String
    val vars: Map<String, String>
}
