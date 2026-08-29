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
import de.solidblocks.cloud.api.attribute
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.ensureLookup
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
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
 * Where to report and what to file it under are the run's properties, not the resource's or this
 * provisioner's: one provisioning run covers a whole resource group, every event it produces
 * belongs to the same deployment, and the callback authenticates as that deployment's machine. So
 * both arrive as run attributes on the contexts - [AnsibleRun] for the reporting, [PreviousRun]
 * for the diff - and a resource says only which roles to apply.
 */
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

    /**
     * Ansible-playbook has no plan mode, so the machine's state cannot be diffed - but whether the
     * last application went through can. A clean previous run is up to date; a failed one has
     * changes, so a failed apply gets retried instead of the next diff papering over it; no run at
     * all means the roles are missing outright. Without run tracking the roles stay up to date and
     * ride along whenever the surrounding group is applied, as they always did.
     *
     * All of that is about a run, and a run is about a machine. A machine being replaced, or not
     * there at all, takes the roles a previous run applied with it - so either has changes
     * whatever that run said, and the roles are applied again to whichever machine comes up.
     *
     * Both are asked, because they answer for different machines: a machine diffed in this run
     * says so through its pending change, and a machine the run never diffed - the deployment's
     * group holds a lookup to it, not the server itself - is only knowable by looking it up.
     */
    override suspend fun diff(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> =
        Success(
            ResourceDiff(
                resource,
                if (context.hasPendingChange(resource.server) || machineIsGone(resource, context)) {
                    has_changes
                } else {
                    when (context.attribute<PreviousRun>() ?: PreviousRun.UNKNOWN) {
                        PreviousRun.NONE -> missing
                        PreviousRun.FAILED -> has_changes
                        PreviousRun.SUCCEEDED -> up_to_date
                        PreviousRun.UNKNOWN -> up_to_date
                    }
                },
            ),
        )

    /**
     * Whether the machine the roles belong to is not there. A lookup this run cannot make - no
     * provider for the machine's kind, or a provider that failed - says nothing either way, and
     * says it about a machine that may well be running: the previous run decides then, which is
     * what happened before there was a lookup here at all.
     */
    private fun machineIsGone(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ) = runCatching { context.lookup(resource.server) }.fold(onSuccess = { it == null }, onFailure = { false })

    override suspend fun apply(
        resource: AnsibleRoles,
        context: ProvisionerApplyContext,
    ): Result<AnsibleRolesRuntime> {
        // First, before the machine is touched at all: a role set that cannot be assembled is a
        // failure of the resource, and there is nothing to learn from waiting five minutes for
        // ssh to find out. Whatever the block looks up, it resolves through this run's context.
        val roles =
            runCatching { resource.roles(context) }
                .getOrElse { return Error("assembling the roles for ${resource.server.logText()} failed: ${it.message}") }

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

            val run = context.attribute<AnsibleRun>()

            logger.info { "applying roles ${roles.map { it.name }} to ${resource.server.logText()} ($ip)" }
            ansible.applyRoles(
                Ansible.Host(ip, resource.user ?: serverRuntime.sshUser, keyFile),
                roles,
                httpNotifyUrl = run?.notifyUrl,
                httpNotifyToken = run?.notifyToken,
                eventMetadata = run?.eventMetadata().orEmpty(),
                // Every playbook line under the machine it ran against: several servers apply
                // roles at once, and the run is only findable in the log if its lines say which.
                log = { line -> logger.info { "[${resource.server.name}] $line" } },
            )

            Success(AnsibleRolesRuntime(roles.map { it.name }))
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
