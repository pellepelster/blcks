package de.solidblocks.cloud.ansible.roles

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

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

    @Test
    fun `compiled python is not part of the digest`() {
        role("storage")
        write("blcks/cloud/plugins/callback/http_notify.py", "print('one')")
        val before = content().digest("blcks.cloud.storage")

        write("blcks/cloud/plugins/callback/__pycache__/http_notify.cpython-312.pyc", "bytecode")

        content().digest("blcks.cloud.storage") shouldBe before
    }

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
