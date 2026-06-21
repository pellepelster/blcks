package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

/** Owns the `Environment` entity; the only code that talks to [EnvironmentsRepository]. */
@Service
class EnvironmentService(
    private val environmentsRepository: EnvironmentsRepository,
) {
    fun create(
        tenant: TenantId,
        name: String,
        sshPrivateKey: String,
        sshPublicKey: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity =
        environmentsRepository.create(
            tenant = tenant,
            name = name,
            sshPrivateKey = sshPrivateKey,
            sshPublicKey = sshPublicKey,
            publicDefault = publicDefault,
            permissions = permissions,
        )

    fun getDefault(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = environmentsRepository.list(tenant, permissions).find { it.publicDefault }
}
