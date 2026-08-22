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
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText
import kotlin.reflect.KClass

/**
 * Applies roles and reports what ansible did back to the controller.
 *
 * Where to report and what to file it under are the run's properties, not the resource's: one
 * provisioning run covers a whole resource group, every event it produces belongs to the same
 * deployment, and the callback authenticates as that deployment's machine. So they are constructor
 * arguments, handed in by whoever built this provisioner for the run
 * (`ProvisionerFactory`), and a resource says only which roles to apply.
 */
class AnsibleRolesProvisioner(
    private val ansible: Ansible,
    val run: AnsibleRun? = null,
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

        // A machine that was just created answers on its address long before sshd does, and
        // ansible has no wait of its own: it reports the host unreachable and the whole apply
        // fails. Nothing retries that - the roles diff as up-to-date - so the wait belongs here.
        if (!awaitSsh(ip, serverRuntime.sshPort, resource.server.logText())) {
            return Error("${resource.server.logText()} did not accept ssh on port ${serverRuntime.sshPort} within $SSH_WAIT")
        }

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

            logger.info { "applying roles ${resource.roles.map { it.name }} to ${resource.server.logText()} ($ip)" }
            ansible.applyRoles(
                Ansible.Host(ip, resource.user ?: serverRuntime.sshUser, keyFile),
                resource.roles,
                httpNotifyUrl = run?.notifyUrl,
                httpNotifyToken = run?.notifyToken,
                eventMetadata = run?.eventMetadata().orEmpty(),
                // Every playbook line under the machine it ran against: several servers apply
                // roles at once, and the run is only findable in the log if its lines say which.
                log = { line -> logger.info { "[${resource.server.name}] $line" } },
            )

            Success(AnsibleRolesRuntime(resource.roles.map { it.name }))
        } catch (e: Exception) {
            Error("applying roles to ${resource.server.logText()} failed: ${e.message}")
        } finally {
            keyFile.deleteIfExists()
        }
    }

    /** Polls until the machine accepts a tcp connection on its ssh port, or [SSH_WAIT] passes. */
    private fun awaitSsh(
        host: String,
        port: Int,
        logText: String,
    ): Boolean {
        val deadline = Instant.now().plus(SSH_WAIT)
        var reported = false

        while (Instant.now().isBefore(deadline)) {
            val reachable =
                runCatching {
                    Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS) }
                }.isSuccess

            if (reachable) return true

            if (!reported) {
                logger.info { "waiting for $logText to accept ssh on $host:$port" }
                reported = true
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }

        return false
    }

    override val supportedLookupType: KClass<*> = AnsibleRolesLookup::class

    override val supportedResourceType: KClass<*> = AnsibleRoles::class

    companion object {
        private val SSH_WAIT: Duration = Duration.ofMinutes(5)

        private const val CONNECT_TIMEOUT_MILLIS = 5_000

        private const val POLL_INTERVAL_MILLIS = 2_000L
    }
}
