package de.solidblocks.provider.libvirt

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

@ExtendWith(LibvirtCleanupExtension::class)
@Tag("integration")
class LibvirtVmProvisionerIntegrationTest {
    private val provisioner = LibvirtVmProvisioner(LibVirtWrapper())

    private val lookupContext = object : ProvisionerLookupContext {}
    private val applyContext = object : ProvisionerApplyContext {}
    private val diffContext = object : ProvisionerDiffContext {}
    private val destroyContext = object : ProvisionerDestroyContext {}

    @Test
    fun `apply creates a running vm and diff tracks shape drift`() =
        runBlocking {
            val name = "test-${(1..12).map { ('a'..'z').random() }.joinToString("")}"
            val resource = LibvirtVm(name, cpu = 1, memory = 1, disk = 4)

            try {
                provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.missing

                val applied = provisioner.apply(resource, applyContext)
                applied.shouldBeInstanceOf<Success<LibvirtVmRuntime>>()
                applied.data.running shouldBe true
                applied.data.ip.shouldNotBeNull()

                val runtime = provisioner.lookup(LibvirtVmLookup(name), lookupContext)
                runtime.shouldNotBeNull()
                assertSoftly(runtime) {
                    cpu shouldBe 1
                    memory shouldBe 1
                    disk shouldBe 4
                }

                provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.up_to_date

                assertSoftly(provisioner.diff(LibvirtVm(name, cpu = 2, memory = 2, disk = 8), diffContext).diffData()) {
                    status shouldBe ResourceDiffStatus.has_changes
                    needsRecreate() shouldBe true
                    changes shouldHaveSize 3
                    val cpuChange = changes.single { it.name == "cpu" }
                    cpuChange.expectedValue shouldBe 2
                    cpuChange.actualValue shouldBe 1
                    cpuChange.triggersRecreate shouldBe true
                }
            } finally {
                provisioner.destroy(LibvirtVmLookup(name), destroyContext) shouldBe true
            }

            provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.missing
            provisioner.lookup(LibvirtVmLookup(name), lookupContext).shouldBeNull()
        }
}
