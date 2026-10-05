package de.solidblocks.cloud.ansible.roles

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.relativeTo

class RoleContent(
    private val collectionsRoot: Path,
) {
    private val digests = ConcurrentHashMap<String, String>()

    fun digest(role: String): String = digests.computeIfAbsent(role, ::compute)

    private fun compute(role: String): String {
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

    private fun sharedDirs() =
        SHARED.map { collectionsRoot.resolve("ansible_collections/$COLLECTION/$it") }.filter { Files.isDirectory(it) }

    private fun filesOf(dir: Path): List<Pair<String, Path>> =
        Files.walk(dir).use { paths ->
            paths
                .filter { it.isRegularFile() && !isIgnored(it) }
                .map { it.relativeTo(collectionsRoot).toString() to it }
                .toList()
        }

    private fun isIgnored(file: Path) =
        file.name in IGNORED_NAMES ||
            file.name.endsWith(".pyc") ||
            file.any { it.name == "__pycache__" }

    companion object {
        const val NONE = ""

        private const val COLLECTION = "blcks/cloud"

        private val SHARED = listOf("plugins", "meta")

        private val IGNORED_NAMES = setOf("README.md")

        private val IMPORTS =
            mapOf(
                "blcks.cloud.victorialogs" to setOf("blcks.cloud.docker_quadlet"),
            )

        internal fun declaredImports() = IMPORTS
    }
}
