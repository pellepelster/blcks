package de.solidblocks.cloud.ansible.roles

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

interface TypedRole {
    val name: String
    val vars: Map<String, String>

    /**
     * Vars that say nothing about what the role is told to do: a credential minted fresh on every
     * call, whose value differs each time nothing about the role changed. They are applied like
     * any other var and left out of the fingerprint [RoleMarkers] takes, which would otherwise
     * never match the one a machine carries and would apply the roles again on every diff.
     *
     * Only for a value that is genuinely new each time it is read. A value that changes when
     * something changed - a rotated password, a new port - is exactly what the fingerprint is for.
     */
    val volatileVars: Set<String> get() = emptySet()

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
