package de.solidblocks.cloud.backend.servertype

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The admin endpoint hands the name, the provider and the disk type over verbatim, so each is
 * refused as invalid input here rather than by the guard the write path keeps for its invariants.
 */
@BackendServiceTest
class ServerTypeServiceTest
    @Autowired
    constructor(
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
    ) {
        @Test
        fun `create rejects a provider that is not known`() {
            val error =
                shouldThrow<ValidationErrorsException> {
                    serverTypeService.create("cx21", "nowhere", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.INVALID_VALUE
            error.errors.single().field shouldBe "provider"
        }

        @Test
        fun `create rejects a disk type the model does not have`() {
            providerService.create(LIBVIRT, LIBVIRT, adminPermissions())

            val error =
                shouldThrow<ValidationErrorsException> {
                    serverTypeService.create("cx21", LIBVIRT, 2, 4096, 40, "floppy", adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.INVALID_CHOICE
            error.errors.single().field shouldBe "diskType"
        }

        @Test
        fun `create rejects a name no entity could carry`() {
            // ':' and '*' are what the srn permission grammar reserves, which is why the model
            // refuses them; the refusal belongs to the request rather than to the write path
            val error =
                shouldThrow<ValidationErrorsException> {
                    serverTypeService.create("cx21:*", LIBVIRT, 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.PATTERN
            error.errors.single().field shouldBe "name"
        }

        @Test
        fun `create stores the server type it was given`() {
            providerService.create(LIBVIRT, LIBVIRT, adminPermissions())

            val created = serverTypeService.create("cx21", LIBVIRT, 2, 4096, 40, DiskType.NVME.literal, adminPermissions())

            created.name.name shouldBe "cx21"
            created.diskType shouldBe DiskType.NVME
            created.provider.name.name shouldBe LIBVIRT
        }

        companion object {
            private const val LIBVIRT = "libvirt"
        }
    }
