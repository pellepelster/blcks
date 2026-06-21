package de.solidblocks.cloud.backend.servertype

import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import org.springframework.stereotype.Service

/**
 * Owns the `ServerType` entity; the only code that talks to [ServerTypesRepository].
 * A server type belongs to a provider, so it depends on [ProviderService] to
 * resolve the provider by name rather than touching the provider repository.
 */
@Service
class ServerTypeService(
    private val serverTypesRepository: ServerTypesRepository,
    private val providerService: ProviderService,
) {
    fun create(
        name: String,
        provider: String,
        cpus: Int,
        memory: Long,
        diskSize: Long,
        diskType: String,
        permissions: ResourcePermissions,
    ): ServerTypeEntity {
        val resolvedProvider =
            providerService.getByName(ProviderName(provider), permissions)
                ?: throw IllegalArgumentException("unknown provider '$provider'")

        return serverTypesRepository.create(
            name = name,
            provider = resolvedProvider.id,
            cpus = cpus,
            memory = memory,
            diskSize = diskSize,
            diskType = DiskType.fromLiteral(diskType),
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
}
