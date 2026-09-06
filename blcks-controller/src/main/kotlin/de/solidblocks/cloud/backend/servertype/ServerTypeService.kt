package de.solidblocks.cloud.backend.servertype

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateEntityName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import org.springframework.stereotype.Service

@Service
class ServerTypeService(
    private val serverTypesRepository: ServerTypesRepository,
    private val providerService: ProviderService,
) {
    /**
     * The name, the provider and the disk type are taken verbatim from the request, so each is
     * reported as invalid input here. Left to the write path, a bad one raises from a guard that
     * is there for an invariant and answers 500.
     */
    fun create(
        name: String,
        provider: String,
        cpus: Int,
        memory: Long,
        diskSize: Long,
        diskType: String,
        permissions: ResourcePermissions,
    ): ServerTypeEntity {
        (validateEntityName("name", name) + validateEntityName(PROVIDER_FIELD, provider)).throwIfInvalid()

        val resolvedDiskType =
            DiskType.entries.firstOrNull { it.literal == diskType }
                ?: throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.INVALID_CHOICE,
                            "diskType",
                            "'diskType' is one of " + DiskType.entries.joinToString(", ") { "'" + it.literal + "'" },
                        ),
                    ),
                )

        val resolvedProvider =
            providerService.getByName(ProviderName(provider), permissions)
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, PROVIDER_FIELD, "unknown provider '$provider'")),
                )

        return serverTypesRepository.create(
            name = name,
            provider = resolvedProvider.id,
            cpus = cpus,
            memory = memory,
            diskSize = diskSize,
            diskType = resolvedDiskType,
            permissions = permissions,
        )
    }

    fun getByName(
        name: ServerTypeName,
        permissions: ResourcePermissions,
    ): ServerTypeEntity? = serverTypesRepository.get(name, permissions)

    fun get(
        id: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerTypeEntity? = serverTypesRepository.get(id, permissions)

    fun list(permissions: ResourcePermissions): List<ServerTypeEntity> = serverTypesRepository.list(permissions)

    companion object {
        private const val PROVIDER_FIELD = "provider"
    }
}
