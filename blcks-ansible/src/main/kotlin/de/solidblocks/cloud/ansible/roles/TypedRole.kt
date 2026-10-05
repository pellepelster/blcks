package de.solidblocks.cloud.ansible.roles

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

interface TypedRole {
    val name: String
    val vars: Map<String, String>

    val volatileVars: Set<String> get() = emptySet()

    val gathersFacts: Boolean get() = true

    val removalVars: Map<String, String>? get() = null

    val files: Map<String, RoleFile> get() = emptyMap()
}

class RoleFile(
    val filename: String,
    val open: () -> InputStream,
) {
    companion object {
        fun of(path: Path) = RoleFile(path.fileName.toString()) { Files.newInputStream(path) }
    }
}
