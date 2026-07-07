package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provider.libvirt.LibvirtCleanupExtension
import de.solidblocks.provider.libvirt.LibvirtConfiguration
import de.solidblocks.provider.libvirt.LibvirtVm
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        LibvirtConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class, LibvirtCleanupExtension::class)
class ProvisionerTest
    @Autowired
    constructor(
        private val provisioner: Provisioner,
        private val tenantsService: TenantsService,
    ) {
        @Test
        fun `diff and apply flow`() {
            val tenant = tenantsService.create(randomName("tenant"), ResourcePermissions.adminPermissions())

            val sshPrivateKey = SecretLookup(SecretType.EnvironmentSshPrivateKey, tenant.environments.single().id)
            val sshPublicKey = SecretLookup(SecretType.EnvironmentSshPublicKey, tenant.environments.single().id)

            val resource = LibvirtVm(randomName("server"), sshPrivateKey, sshPublicKey, cpu = 1, memory = 1, disk = 4)
            val rg = ResourceGroup(randomName("rg"), listOf(resource))

            val result = provisioner.diff(listOf(rg)).shouldBeInstanceOf<Success<Map<ResourceGroup, List<ResourceDiff>>>>()

            result.data shouldHaveSize 1
            val diffs = result.data[rg]!!
            diffs shouldHaveSize 1
            assertSoftly(diffs[0]) {
                it.status shouldBe missing
            }

            provisioner.apply(result.data)

            val resultAfterCreate =
                provisioner.diff(listOf(rg)).shouldBeInstanceOf<Success<Map<ResourceGroup, List<ResourceDiff>>>>()

            resultAfterCreate.data shouldHaveSize 1
            val diffsAfterCreate = resultAfterCreate.data[rg]!!
            diffsAfterCreate shouldHaveSize 1

            assertSoftly(diffsAfterCreate[0]) {
                it.status shouldBe up_to_date
            }
        }
    }
