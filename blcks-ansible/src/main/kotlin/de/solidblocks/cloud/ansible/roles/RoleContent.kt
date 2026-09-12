package de.solidblocks.cloud.ansible.roles

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.relativeTo

/**
 * What the bundled roles would do, as one digest per role - as opposed to what a role was told,
 * which is its vars.
 *
 * [RoleMarkers.of] takes the digest into the fingerprint, so a role whose tasks or templates
 * changed is applied again even when every var it is given is the same. Without it a release that
 * only changed a role's own files would leave every machine on the roles of the release before it:
 * the collection travels inside the application jar, so nothing else in the fingerprint moves.
 *
 * The digest has to be the same in every process that reads the same collection, or the markers of
 * one controller would never match the markers another controller wrote and every diff would apply
 * everything. So it is taken over the relative path and the bytes of each file, and over nothing
 * that is a property of this extraction of the collection - no timestamps, no absolute paths, no
 * order the file system happens to report.
 *
 * @param collectionsRoot the directory holding `ansible_collections`, as
 *   [de.solidblocks.cloud.ansible.BundledAnsibleCollections.root] resolves it: the repository's own
 *   tree when the classes are loaded from a directory, and a tree extracted from the jar when they
 *   are not.
 */
class RoleContent(
    private val collectionsRoot: Path,
) {
    // The collection cannot change while this process runs: it is either the jar's extraction,
    // which is written once, or the tree a developer edits between runs of the application.
    private val digests = ConcurrentHashMap<String, String>()

    /**
     * The digest of [role], named as a role is named in a play (`blcks.cloud.storage`).
     *
     * [NONE] for a role this collection does not hold - a role of `ansible.builtin` or of an
     * installed community collection. What those do is pinned by the image (`requirements.yml` and
     * the Dockerfile's `ANSIBLE_CORE_VERSION`), which this cannot read and does not answer for.
     */
    fun digest(role: String): String = digests.computeIfAbsent(role, ::compute)

    private fun compute(role: String): String {
        // Its own directory first: a role this collection does not hold answers for nothing, not
        // even for the shared files, which say nothing about a role of another collection.
        val own = roleDir(role) ?: return NONE
        val roots = listOf(own) + imports(role).mapNotNull { roleDir(it) } + sharedDirs()

        val files = roots.flatMap { filesOf(it) }.sortedBy { (path, _) -> path }

        val digest = MessageDigest.getInstance("SHA-256")
        files.forEach { (path, file) ->
            digest.update(path.toByteArray())
            digest.update(Files.readAllBytes(file))
        }

        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * [role] and every role it imports, transitively. A role that is imported by another is part of
     * what that role does, so a change in it has to change the importing role's digest as well.
     */
    private fun imports(role: String): Set<String> {
        val seen = mutableSetOf<String>()
        val pending = ArrayDeque(IMPORTS[role].orEmpty())

        while (pending.isNotEmpty()) {
            val next = pending.removeFirst()
            if (seen.add(next)) {
                pending.addAll(IMPORTS[next].orEmpty())
            }
        }

        return seen
    }

    /**
     * Where [role] lives, or null when this collection does not hold it. A role is named
     * `<namespace>.<collection>.<role>`, and a collection lays its roles out below
     * `ansible_collections/<namespace>/<collection>/roles`.
     */
    private fun roleDir(role: String): Path? {
        val segments = role.split('.')
        if (segments.size != 3) {
            return null
        }

        val (namespace, collection, name) = segments
        return collectionsRoot
            .resolve("ansible_collections/$namespace/$collection/roles/$name")
            .takeIf { Files.isDirectory(it) }
    }

    /**
     * The collection's files that are not a role's own and that every play reads: the plugins - the
     * callback that posts a run's events is one - and the runtime metadata that says which module
     * a short name resolves to.
     */
    private fun sharedDirs() =
        SHARED.map { collectionsRoot.resolve("ansible_collections/$COLLECTION/$it") }.filter { Files.isDirectory(it) }

    /** Every file below [dir] as its path relative to [collectionsRoot], paired with the file. */
    private fun filesOf(dir: Path): List<Pair<String, Path>> =
        Files.walk(dir).use { paths ->
            paths
                .filter { it.isRegularFile() && !isIgnored(it) }
                .map { it.relativeTo(collectionsRoot).toString() to it }
                .toList()
        }

    /**
     * Whether [file] says nothing about what a role does.
     *
     * Documentation is left out so that a typo fixed in a README does not apply every role on every
     * machine again. Compiled python is left out because it is a build artifact of whoever ran
     * ansible last: it is kept out of the jar as well (see the module's `build.gradle.kts`), so
     * hashing it would make a developer's tree and a deployed image disagree.
     */
    private fun isIgnored(file: Path) =
        file.name in IGNORED_NAMES ||
            file.name.endsWith(".pyc") ||
            file.any { it.name == "__pycache__" }

    companion object {
        /** What a role outside the bundled collection digests to. */
        const val NONE = ""

        private const val COLLECTION = "blcks/cloud"

        private val SHARED = listOf("plugins", "meta")

        private val IGNORED_NAMES = setOf("README.md")

        /**
         * The roles a role applies through `import_role`, by role name.
         *
         * Stated here because the roles cannot state it: `meta/main.yml` declares `dependencies:
         * []` for all of them, and an import inside `tasks/` is invisible to the collection's
         * metadata. `RoleContentImportsTest` reads the collection and fails when this map and the
         * imports in it drift apart, which is the one thing here that goes stale quietly.
         */
        private val IMPORTS =
            mapOf(
                "blcks.cloud.vector_controller" to setOf("blcks.cloud.docker_quadlet"),
                "blcks.cloud.victorialogs" to setOf("blcks.cloud.docker_quadlet"),
            )

        /** What [IMPORTS] says, for the test that checks it against the collection. */
        internal fun declaredImports() = IMPORTS
    }
}
