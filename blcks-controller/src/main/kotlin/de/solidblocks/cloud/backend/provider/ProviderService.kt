package de.solidblocks.cloud.backend.provider

import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateDescription
import de.solidblocks.cloud.controller.utils.validateEntityName
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

@Service
class ProviderService(
    private val providersRepository: ProvidersRepository,
) {
    /**
     * The name is taken verbatim from the request, so it is checked here rather than on the write
     * path, where the model's guard is the last resort and a refusal there is a 500. The
     * [description] is optional; only its length is checked, and both fields are reported
     * together so a request with two bad fields gets two errors.
     */
    fun create(
        name: String,
        type: String,
        permissions: ResourcePermissions,
        description: String? = null,
    ): ProviderEntity {
        (validateEntityName("name", name) + validateDescription("description", description)).throwIfInvalid()

        return providersRepository.create(name, type, permissions, description)
    }

    fun getByName(
        name: ProviderName,
        permissions: ResourcePermissions,
    ): ProviderEntity? = providersRepository.get(name, permissions)

    fun list(permissions: ResourcePermissions): List<ProviderEntity> = providersRepository.list(permissions)
}
