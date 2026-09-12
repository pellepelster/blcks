package de.solidblocks.cloud.ansible.roles

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * Taken over a collection this test lays out itself, not over the bundled one: a digest of the real
 * roles would change with every edit to a role, and these say what the digest answers for rather
 * than what the roles currently hold.
 */
class RoleContentTest {
    @TempDir
    lateinit var root: Path

    private fun write(
        path: String,
        content: String,
    ) {
        val file = root.resolve("ansible_collections/$path")
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun role(
        name: String,
        tasks: String = "- name: do it",
    ) = write("blcks/cloud/roles/$name/tasks/main.yml", tasks)

    private fun content() = RoleContent(root)

    @Test
    fun `a role digests to a hash of what it holds`() {
        role("storage")

        content().digest("blcks.cloud.storage") shouldMatch Regex("[0-9a-f]{64}")
    }

    @Test
    fun `a role whose files changed digests differently`() {
        role("storage", tasks = "- name: do it")
        val before = content().digest("blcks.cloud.storage")

        role("storage", tasks = "- name: do it differently")

        content().digest("blcks.cloud.storage") shouldNotBe before
    }

    /** A template is as much of what a role does as its tasks are. */
    @Test
    fun `a file anywhere below the role is part of the digest`() {
        role("storage")
        write("blcks/cloud/roles/storage/templates/unit.j2", "[Unit]")
        val before = content().digest("blcks.cloud.storage")

        write("blcks/cloud/roles/storage/templates/unit.j2", "[Unit]\nAfter=network.target")

        content().digest("blcks.cloud.storage") shouldNotBe before
    }

    @Test
    fun `two roles do not answer for each other`() {
        role("storage")
        role("common")
        val storage = content().digest("blcks.cloud.storage")

        role("common", tasks = "- name: something else entirely")

        content().digest("blcks.cloud.storage") shouldBe storage
    }

    /**
     * The case the import map exists for: `meta/main.yml` says `dependencies: []` for every role, so
     * nothing but the map says that a change in the quadlet role changes what victorialogs does.
     */
    @Test
    fun `a role answers for the roles it imports`() {
        role("victorialogs")
        role("docker_quadlet")
        val before = content().digest("blcks.cloud.victorialogs")

        role("docker_quadlet", tasks = "- name: pull another image")

        content().digest("blcks.cloud.victorialogs") shouldNotBe before
    }

    @Test
    fun `a role that imports nothing does not answer for the imported role`() {
        role("storage")
        role("docker_quadlet")
        val before = content().digest("blcks.cloud.storage")

        role("docker_quadlet", tasks = "- name: pull another image")

        content().digest("blcks.cloud.storage") shouldBe before
    }

    /** The callback that posts a run's events is a plugin, and every play loads it. */
    @Test
    fun `the collection's plugins are part of every role's digest`() {
        role("storage")
        write("blcks/cloud/plugins/callback/http_notify.py", "print('one')")
        val before = content().digest("blcks.cloud.storage")

        write("blcks/cloud/plugins/callback/http_notify.py", "print('two')")

        content().digest("blcks.cloud.storage") shouldNotBe before
    }

    @Test
    fun `documentation is not part of the digest`() {
        role("storage")
        write("blcks/cloud/roles/storage/README.md", "how to use it")
        val before = content().digest("blcks.cloud.storage")

        write("blcks/cloud/roles/storage/README.md", "how to use it, said better")

        content().digest("blcks.cloud.storage") shouldBe before
    }

    /**
     * Compiled python is a build artifact of whoever ran ansible last and is kept out of the jar, so
     * hashing it would make a developer's tree and a deployed image disagree about the same role.
     */
    @Test
    fun `compiled python is not part of the digest`() {
        role("storage")
        write("blcks/cloud/plugins/callback/http_notify.py", "print('one')")
        val before = content().digest("blcks.cloud.storage")

        write("blcks/cloud/plugins/callback/__pycache__/http_notify.cpython-312.pyc", "bytecode")

        content().digest("blcks.cloud.storage") shouldBe before
    }

    /**
     * Two controllers of one release have to agree, or the markers one wrote would never match what
     * the other computes and every diff would apply every role again.
     */
    @Test
    fun `the same collection digests the same in another reader`() {
        role("storage")

        content().digest("blcks.cloud.storage") shouldBe content().digest("blcks.cloud.storage")
    }

    @Test
    fun `a role this collection does not hold digests to nothing`() {
        role("storage")

        content().digest("ansible.builtin.setup") shouldBe RoleContent.NONE
        content().digest("blcks.cloud.absent") shouldBe RoleContent.NONE
        content().digest("not-a-role-name") shouldBe RoleContent.NONE
    }
}
