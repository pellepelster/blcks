package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.ensureLookup
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText
import kotlin.reflect.KClass

@Component
class AnsibleRolesProvisioner(
    private val ansible: Ansible,
) : ResourceLookupProvider<AnsibleRolesLookup, AnsibleRolesRuntime>,
    ResourceProvisioner<AnsibleRoles, AnsibleRolesRuntime, AnsibleRolesLookup> {
    private val logger = KotlinLogging.logger {}

    // Role application leaves no queryable state behind; null keeps the registry contract intact.
    override suspend fun lookup(
        lookup: AnsibleRolesLookup,
        context: ProvisionerLookupContext,
    ): AnsibleRolesRuntime? = null

    // ansible-playbook has no plan mode; the roles are idempotent and re-applied
    // whenever the surrounding resource group is applied.
    override suspend fun diff(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> = Success(ResourceDiff(resource, up_to_date))

    override suspend fun apply(
        resource: AnsibleRoles,
        context: ProvisionerApplyContext,
    ): Result<AnsibleRolesRuntime> {
        val serverRuntime = context.ensureLookup(resource.server)
        val ip = serverRuntime.ipAddress ?: return Error("${resource.server.logText()} has no ip address")
        val sshPrivateKey = context.ensureLookup(resource.sshPrivateKey)

        val keyFile =
            Files.createTempFile(
                "blcks-ansible-key-",
                "",
                PosixFilePermissions.asFileAttribute(
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                ),
            )

        return try {
            keyFile.writeText(sshPrivateKey.value)

            val httpNotifyToken = resource.httpNotify?.token?.let { context.ensureLookup(it).value }

            logger.info { "applying roles ${resource.roles.map { it.name }} to ${resource.server.logText()} ($ip)" }
            ansible.applyRoles(
                Ansible.Host(ip, resource.user, keyFile),
                resource.roles,
                httpNotifyUrl = resource.httpNotify?.url,
                httpNotifyToken = httpNotifyToken,
                eventMetadata = resource.eventMetadata,
            )

            Success(AnsibleRolesRuntime(resource.roles.map { it.name }))
        } catch (e: Exception) {
            Error("applying roles to ${resource.server.logText()} failed: ${e.message}")
        } finally {
            keyFile.deleteIfExists()
        }
    }

    override val supportedLookupType: KClass<*> = AnsibleRolesLookup::class

    override val supportedResourceType: KClass<*> = AnsibleRoles::class
}
