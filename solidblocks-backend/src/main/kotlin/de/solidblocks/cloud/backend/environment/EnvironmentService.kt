package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

/** Owns the `Environment` entity; the only code that talks to [EnvironmentsRepository]. */
@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
) {
    fun create(
        tenant: TenantId,
        name: String,
        sshPrivateKey: String,
        sshPublicKey: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        val environment =
            repository.create(
                tenant = tenant,
                name = name,
                sshPrivateKey = sshPrivateKey,
                sshPublicKey = sshPublicKey,
                publicDefault = publicDefault,
                permissions = permissions,
            )
        activityLogService.log(environment, ActivityLogSeverity.info, "environment '${environment.name.name}' created")
        return environment
    }

    fun getDefault(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = repository.list(tenant, permissions).find { it.publicDefault }

    fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)
}
