package de.solidblocks.cloud.ansible.roles

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

interface TypedRole {
    val name: String
    val vars: Map<String, String>

    /**
     * Content the role needs on the control node, keyed by the var naming it: the file is staged
     * in the run's working directory and the var is set to its path there. Lets a role take bytes
     * that have no filesystem path of their own (an artifact in the blob storage) without the
     * caller having to manage a temp file across diff and apply.
     */
    val files: Map<String, RoleFile> get() = emptyMap()
}

/** [filename] keeps the extension modules like C(unarchive) dispatch on. */
class RoleFile(
    val filename: String,
    val open: () -> InputStream,
) {
    companion object {
        fun of(path: Path) = RoleFile(path.fileName.toString()) { Files.newInputStream(path) }
    }
}
