package de.solidblocks.cloud.backend.provider

import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

@Service
class ProviderService(
    private val providersRepository: ProvidersRepository,
    private val secretService: SecretService,
) {
    fun create(
        name: String,
        type: String,
        permissions: ResourcePermissions,
    ): ProviderEntity = providersRepository.create(name, type, permissions)

    fun getByName(
        name: ProviderName,
        permissions: ResourcePermissions,
    ): ProviderEntity? = providersRepository.get(name, permissions)

    fun list(permissions: ResourcePermissions): List<ProviderEntity> = providersRepository.list(permissions)
}
