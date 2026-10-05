package de.solidblocks.cloud.ansible.roles

import de.solidblocks.cloud.ansible.BundledAnsibleCollections
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

class RoleContentImportsTest {
    private val rolesDir = BundledAnsibleCollections.root.resolve("ansible_collections/blcks/cloud/roles")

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
