package de.solidblocks.cloud.backend.provider

import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.model.entities.ProviderId
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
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

    /** Sets or replaces the provider api key. */
    fun setApiKey(
        id: ProviderId,
        apiKey: String,
        permissions: ResourcePermissions,
    ) {
        val provider =
            providersRepository.get(id, permissions)
                ?: throw IllegalArgumentException("provider ${id.uuid} not found")

        secretService.rotate(SecretType.ProviderApiKey, provider.id, apiKey)
    }

    fun apiKey(
        id: ProviderId,
        permissions: ResourcePermissions,
    ): String? = providersRepository.get(id, permissions)?.let { secretService.get(SecretType.ProviderApiKey, it.id) }
}
