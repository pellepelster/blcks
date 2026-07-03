package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service

/** Owns the `Environment` entity; the only code that talks to [EnvironmentsRepository]. */
@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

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
                sshPrivateKey =
                    EncryptedSecret.encrypt(
                        baseConfiguration.activeKey,
                        baseConfiguration.activeKeyVersion,
                        sshPrivateKey,
                    ),
                sshPublicKey = sshPublicKey,
                publicDefault = publicDefault,
                permissions = permissions,
            )
        activityLogService.log(environment, ActivityLogSeverity.info, "environment '${environment.name.name}' created")
        return environment
    }

    /** Re-encrypts ssh private keys still on an older key version with the active key. */
    @EventListener(ApplicationReadyEvent::class)
    fun rotateSshPrivateKeys() {
        if (environment.isOpenApiProfile()) {
            return
        }

        val activeVersion = baseConfiguration.activeKeyVersion
        val rotated =
            repository
                .list(adminPermissions())
                .filter { it.sshPrivateKey.keyVersion < activeVersion }
                .count {
                    val plainText =
                        it.sshPrivateKey.decrypt(baseConfiguration.keyForVersion(it.sshPrivateKey.keyVersion))
                    repository.updateSshPrivateKey(
                        it.id,
                        it.sshPrivateKey.keyVersion,
                        EncryptedSecret.encrypt(baseConfiguration.activeKey, activeVersion, plainText),
                    )
                }
        if (rotated > 0) {
            logger.info { "rotated $rotated environment ssh private keys to key version $activeVersion" }
        }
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
