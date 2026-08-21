package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtCleanupExtension
import de.solidblocks.provisioner.libvirt.LibvirtConfiguration
import de.solidblocks.provisioner.libvirt.LibvirtVm
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

@ActiveProfiles(TEST_PROFILE)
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
        provisionerFactory: ProvisionerFactory,
        private val tenantService: TenantService,
    ) {
        private val provisioner = provisionerFactory.provisioner()

        @Test
        fun `diff and apply flow`() {
            val tenant = tenantService.create(randomName("tenant"), ResourcePermissions.adminPermissions())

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
