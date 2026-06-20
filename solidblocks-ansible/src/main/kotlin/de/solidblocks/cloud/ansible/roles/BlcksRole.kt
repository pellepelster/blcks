package de.solidblocks.cloud.ansible.roles

interface BlcksRole {
    val role: String
    val vars: Map<String, String>
}