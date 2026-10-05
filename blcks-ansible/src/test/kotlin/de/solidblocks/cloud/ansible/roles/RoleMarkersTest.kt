package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RoleMarkersTest {
    private val storage = StorageRole(volumeDevice = "/dev/vdb")

    @TempDir
    lateinit var root: Path

    private val content by lazy { RoleContent(root) }

    private val tasks by lazy { root.resolve("ansible_collections/blcks/cloud/roles/storage/tasks/main.yml") }

    @BeforeEach
    fun writeCollection() {
        Files.createDirectories(tasks.parent)
        Files.writeString(tasks, "- name: mount it")
    }

    @Test
    fun `a marker per applied role, named after it`() {
        RoleMarkers.of(listOf(CommonRole(), storage)).keys shouldBe
            setOf("blcks.cloud.common", "blcks.cloud.storage")
    }

    @Test
    fun `the fingerprint is a hash, and says nothing about what a role was told`() {
        val marker = RoleMarkers.of(listOf(PostgresStandaloneRole("alpha", "/data", password = "super-secret")))

        val fingerprint = marker.values.single()
        fingerprint shouldMatch Regex("[0-9a-f]{64}")
        fingerprint shouldNotBe "super-secret"
    }

    @Test
    fun `a role told something else fingerprints differently`() {
        RoleMarkers.of(listOf(storage)) shouldNotBe RoleMarkers.of(listOf(StorageRole(volumeDevice = "/dev/vdc")))
    }

    @Test
    fun `a var the role calls volatile is left out of the fingerprint`() {
        fun role(token: String) =
            object : TypedRole {
                override val name = "blcks.cloud.example"
                override val vars = mapOf("port" to "5432", "token" to token)
                override val volatileVars = setOf("token")
            }

        RoleMarkers.of(listOf(role("first"))) shouldBe RoleMarkers.of(listOf(role("second")))
    }

    @Test
    fun `the vars beside a volatile one still say what the role was told`() {
        fun role(port: String) =
            object : TypedRole {
                override val name = "blcks.cloud.example"
                override val vars = mapOf("port" to port, "token" to "minted-anew")
                override val volatileVars = setOf("token")
            }

        RoleMarkers.of(listOf(role("5432"))) shouldNotBe RoleMarkers.of(listOf(role("5433")))
    }

    @Test
    fun `the fingerprint does not depend on the order the vars were built in`() {
        val one =
            object : TypedRole {
                override val name = "blcks.cloud.example"
                override val vars = linkedMapOf("b" to "2", "a" to "1")
            }
        val other =
            object : TypedRole {
                override val name = "blcks.cloud.example"
                override val vars = linkedMapOf("a" to "1", "b" to "2")
            }

        RoleMarkers.of(listOf(one)) shouldBe RoleMarkers.of(listOf(other))
    }

    @Test
    fun `a role applied twice in one run is one marker over both`() {
        val twice = RoleMarkers.of(listOf(storage, StorageRole(volumeDevice = "/dev/vdc")))

        twice shouldHaveSize 1
        twice shouldNotBe RoleMarkers.of(listOf(storage))
        twice shouldNotBe RoleMarkers.of(listOf(StorageRole(volumeDevice = "/dev/vdc")))
    }

    @Test
    fun `the markers of a scope live below var lib, not in etc`() {
        RoleMarkers.dir("deployment1") shouldBe "/var/lib/blcks/roles/deployment1"
    }

    @Test
    fun `a scope that is not a path segment is refused`() {
        shouldThrow<IllegalArgumentException> { RoleMarkers.dir("../../etc") }
        shouldThrow<IllegalArgumentException> { RoleMarkers.dir("a; rm -rf /") }
        shouldThrow<IllegalArgumentException> { RoleMarkers.dir("") }
        shouldThrow<IllegalArgumentException> { RoleMarkers.dir("..") }
    }

    @Test
    fun `a scope is derived from whatever names the run, safely`() {
        RoleMarkers.scopeOf("deployment1") shouldBe "deployment1"
        RoleMarkers.scopeOf("server-1-ansible-roles") shouldBe "server-1-ansible-roles"
        RoleMarkers.scopeOf("a; rm -rf /") shouldBe "a--rm--rf--"
        RoleMarkers.scopeOf("") shouldBe "default"
        RoleMarkers.scopeOf("..") shouldBe "default"
        RoleMarkers.dir(RoleMarkers.scopeOf("../../etc")) shouldBe "/var/lib/blcks/roles/..-..-etc"
    }

    @Test
    fun `the read command lists the markers of one scope as name and fingerprint`() {
        val command = RoleMarkers.readCommand("deployment1")

        command shouldContain "/var/lib/blcks/roles/deployment1/*"
        command shouldContain "exit 0"
    }

    @Test
    fun `what the machine prints reads back as the markers it carries`() {
        RoleMarkers.parse(
            """
            blcks.cloud.common aaaa
            blcks.cloud.storage bbbb
            """.trimIndent(),
        ) shouldBe mapOf("blcks.cloud.common" to "aaaa", "blcks.cloud.storage" to "bbbb")
    }

    @Test
    fun `a machine that printed nothing carries no markers`() {
        RoleMarkers.parse("") shouldBe emptyMap()
        RoleMarkers.parse("\n\n") shouldBe emptyMap()
        RoleMarkers.parse("blcks.cloud.common ") shouldBe emptyMap()
    }

    @Test
    fun `the marker of a run is named after the role and is still a hash`() {
        val markers = RoleMarkers.of(listOf(CommonRole(), storage), content)

        markers.keys shouldBe setOf("blcks.cloud.common", "blcks.cloud.storage")
        markers.values.forEach { it shouldMatch Regex("[0-9a-f]{64}") }
    }

    @Test
    fun `a role whose own files changed leaves another marker`() {
        val before = RoleMarkers.of(listOf(storage), content)

        Files.writeString(tasks, "- name: mount it differently")

        RoleMarkers.of(listOf(storage), RoleContent(root)) shouldNotBe before
    }

    @Test
    fun `a role told something else leaves another marker, as it does without the content`() {
        RoleMarkers.of(listOf(storage), content) shouldNotBe
            RoleMarkers.of(listOf(StorageRole(volumeDevice = "/dev/vdc")), content)
    }
}
