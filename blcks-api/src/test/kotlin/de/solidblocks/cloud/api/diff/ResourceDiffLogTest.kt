package de.solidblocks.cloud.api.diff

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ResourceDiffLogTest {
    private class TestResourceRuntime : BaseInfrastructureResourceRuntime()

    private class TestResourceLookup(
        name: String,
    ) : BaseResourceLookup<TestResourceRuntime>(name, emptySet())

    private class TestResource(
        name: String,
    ) : BaseInfrastructureResource<TestResourceRuntime>(name, emptySet()) {
        override fun asLookup() = TestResourceLookup(name)

        override val lookupType = TestResourceLookup::class
    }

    private fun diff(
        status: ResourceDiffStatus,
        changes: List<ResourceDiffItem> = emptyList(),
        duplicateErrorMessage: String? = null,
    ) = ResourceDiff(TestResource("resource1"), status, duplicateErrorMessage, changes)

    @Test
    fun `a changed resource renders its changes as sub entries`() {
        val entries =
            listOf(
                diff(
                    ResourceDiffStatus.has_changes,
                    listOf(
                        ResourceDiffItem("serverType", changed = true, expectedValue = "cx22", actualValue = "cx11"),
                        ResourceDiffItem("image", triggersRecreate = true),
                    ),
                ),
            ).activityLogEntries()

        entries.single().line shouldBe "resource testresource 'resource1' has changes"
        entries.single().changes shouldContainExactly
            listOf(
                "serverType should be 'cx22' but was 'cx11'",
                "image changed and requires recreate",
            )
    }

    @Test
    fun `an unchanged item of a changed resource is not rendered`() {
        val entries =
            listOf(
                diff(
                    ResourceDiffStatus.has_changes,
                    listOf(
                        ResourceDiffItem("serverType", changed = true),
                        ResourceDiffItem("image"),
                    ),
                ),
            ).activityLogEntries()

        entries.single().changes shouldContainExactly listOf("serverType changed")
    }

    @Test
    fun `a missing resource renders as missing`() {
        listOf(diff(ResourceDiffStatus.missing)).activityLogEntries().single().line shouldBe
            "resource testresource 'resource1' is missing"
    }

    @Test
    fun `a resource whose parent is missing renders as missing without sub entries`() {
        val entry = listOf(diff(ResourceDiffStatus.parent_missing)).activityLogEntries().single()

        entry.line shouldBe "resource testresource 'resource1' is missing"
        entry.changes.shouldBeEmpty()
    }

    @Test
    fun `a tainted resource renders as tainted`() {
        listOf(diff(ResourceDiffStatus.tainted)).activityLogEntries().single().line shouldBe
            "resource testresource 'resource1' is tainted"
    }

    @Test
    fun `a resource of unknown status renders as a warning`() {
        val entry = listOf(diff(ResourceDiffStatus.unknown)).activityLogEntries().single()

        entry.line shouldBe "could not determine status for resource testresource 'resource1'"
        entry.warning shouldBe true
    }

    @Test
    fun `a duplicate renders the error the provisioner reported, as a warning`() {
        val entry =
            listOf(diff(ResourceDiffStatus.duplicate, duplicateErrorMessage = "two of those"))
                .activityLogEntries()
                .single()

        entry.line shouldBe "two of those"
        entry.warning shouldBe true
    }

    @Test
    fun `an up to date resource renders nothing`() {
        listOf(diff(ResourceDiffStatus.up_to_date)).activityLogEntries().shouldBeEmpty()
    }

    @Test
    fun `only the resources with something to do about them are rendered`() {
        val entries =
            listOf(
                diff(ResourceDiffStatus.up_to_date),
                diff(ResourceDiffStatus.missing),
                diff(ResourceDiffStatus.up_to_date),
            ).activityLogEntries()

        entries.map { it.line } shouldContainExactly listOf("resource testresource 'resource1' is missing")
    }
}
