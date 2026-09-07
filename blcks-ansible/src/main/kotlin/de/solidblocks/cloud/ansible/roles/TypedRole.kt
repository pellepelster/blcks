package de.solidblocks.cloud.ansible.roles

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

interface TypedRole {
    val name: String
    val vars: Map<String, String>

    /**
     * Vars that say nothing about what the role is told to do, such as a secret minted fresh on
     * every call. They are applied like any other var and left out of the fingerprint [RoleMarkers]
     * takes, which would otherwise never match and would apply the roles on every diff.
     *
     * Only for a value that is new each time it is read. A value that changes when something
     * changed - a rotated password, a new port - is what the fingerprint is for.
     */
    val volatileVars: Set<String> get() = emptySet()

    /**
     * Whether this role reads anything ansible has to gather from the machine first.
     *
     * Gathering is one round trip and most of the cost of a short run, and a play gathers if any of
     * its roles asks. A role that installs a package and starts a unit needs none; a role that
     * branches on the distribution does.
     */
    val gathersFacts: Boolean get() = true

    /**
     * The vars of a run of this role that takes away what it installed: the same role told to
     * remove, so what it removes is named the way it was installed. Null for a role that leaves
     * what it installed, such as the storage role, which mounts the server's own volume. See
     * [de.solidblocks.cloud.ansible.Ansible.removeRoles].
     *
     * A removal carries no [files]: it names what it takes away.
     */
    val removalVars: Map<String, String>? get() = null

    /**
     * Content the role needs on the control node, keyed by the var naming it: the file is staged in
     * the run's working directory and the var is set to its path. So a role can take bytes with no
     * path of their own, such as an artifact in the blob storage.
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
