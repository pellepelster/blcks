package de.solidblocks.cloud.ansible.roles

import de.solidblocks.cloud.ansible.BundledAnsibleCollections
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * Holds [RoleContent]'s import map against the collection it describes.
 *
 * A role that applies another one through `import_role` is doing what that role does, so a change
 * in the imported role has to change the importing role's digest. Nothing in the collection says
 * which those are - every `meta/main.yml` declares `dependencies: []`, and an import inside
 * `tasks/` is invisible to the metadata - so the map states it by hand. This test is what keeps the
 * map from going quietly stale when a role starts or stops importing another.
 */
class RoleContentImportsTest {
    private val rolesDir = BundledAnsibleCollections.root.resolve("ansible_collections/blcks/cloud/roles")

    /** `import_role:`/`include_role:` followed by `name: blcks.cloud.<role>`, as the tasks write it. */
    private val imported = Regex("""(?:import_role|include_role):\s*\n\s*name:\s*["']?(blcks\.cloud\.[a-z_]+)["']?""")

    @Test
    fun `every role that imports another one is declared`() {
        val found =
            Files
                .list(rolesDir)
                .use { roles -> roles.filter { Files.isDirectory(it) }.toList() }
                .associate { role -> "blcks.cloud.${role.fileName}" to importsOf(role) }
                .filterValues { it.isNotEmpty() }

        found shouldBe RoleContent.declaredImports()
    }

    /** Read from the tasks, where an import lives; a README shows one in an example. */
    private fun importsOf(role: java.nio.file.Path): Set<String> {
        val tasks = role.resolve("tasks")
        if (!Files.isDirectory(tasks)) {
            return emptySet()
        }

        return Files
            .walk(tasks)
            .use { files -> files.filter { it.isRegularFile() }.toList() }
            .flatMap { file -> imported.findAll(file.readText()).map { it.groupValues[1] } }
            .toSet()
    }
}
