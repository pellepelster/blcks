package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ProvisionerRunContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.attribute
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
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
    private val markerReader: RoleMarkerReader,
) : ResourceLookupProvider<AnsibleRolesLookup, AnsibleRolesRuntime>,
    ResourceProvisioner<AnsibleRoles, AnsibleRolesRuntime, AnsibleRolesLookup> {
    private val logger = KotlinLogging.logger {}

    // Role application leaves no queryable state behind; null keeps the registry contract intact.
    override suspend fun lookup(
        lookup: AnsibleRolesLookup,
        context: ProvisionerLookupContext,
    ): AnsibleRolesRuntime? = null

    /**
     * Ansible-playbook has no plan mode, so the machine's state cannot be diffed - but what was
     * applied to the machine last can be read back off it. Every run writes a marker per role,
     * holding a fingerprint of the role and its inputs (see [RoleMarkers]); this compares the
     * markers the machine carries against the ones the roles about to be applied would leave.
     *
     * That is what answers a machine which was deleted and created again: it carries no markers,
     * however cleanly the roles ran on the machine before it. It also answers a role whose inputs
     * changed - a rotated password, a new port - which no record of runs can.
     *
     * A machine that cannot be asked - no address yet, ssh not answering - says nothing either
     * way, and the recorded run decides instead, as it did before there were markers: a clean run
     * is up to date, a failed one has changes so it is retried rather than papered over, no run at
     * all means the roles are missing outright. A failed run has changes whatever the markers say,
     * because the markers a failed run left are the ones of the run before it.
     *
     * A machine that answers as somebody else is the one case that is neither: falling back to the
     * recorded run would report the roles up to date on the strength of a run against a machine
     * that is gone, and nothing downstream would ever say why the deployment stopped moving. That
     * is an error, and it names the machine standing in the way.
     */
    override suspend fun diff(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val previousRun = context.attribute<PreviousRun>() ?: PreviousRun.UNKNOWN

        val status =
            when {
                context.hasPendingChange(resource.server) -> has_changes
                previousRun == PreviousRun.FAILED -> has_changes
                else ->
                    when (val outcome = markerOutcome(resource, context)) {
                        is MarkerOutcome.Known -> outcome.status
                        MarkerOutcome.CannotAsk -> previousRun.status()
                        is MarkerOutcome.WrongHostIdentity ->
                            return Error(
                                "the machine answering for ${resource.server.logText()} at ${outcome.host} presents a " +
                                    "host key that is not the one pinned for it, so it is not the machine this server " +
                                    "was provisioned as and no run against it can succeed. A machine of that name that " +
                                    "blcks did not create has to be removed before the server can converge.",
                            )
                    }
            }

        return Success(ResourceDiff(resource, status))
    }

    /** What the markers say about [resource], or why they could not settle it. */
    private sealed interface MarkerOutcome {
        data class Known(
            val status: ResourceDiffStatus,
        ) : MarkerOutcome

        /** Nothing was learned; the recorded run decides. */
        data object CannotAsk : MarkerOutcome

        /** The machine on the address is not this server's; see [RoleMarkerReadResult.WrongHostIdentity]. */
        data class WrongHostIdentity(
            val host: String,
        ) : MarkerOutcome
    }

    private fun PreviousRun.status() =
        when (this) {
            PreviousRun.NONE -> missing
            PreviousRun.FAILED -> has_changes
            PreviousRun.SUCCEEDED -> up_to_date
            PreviousRun.UNKNOWN -> up_to_date
        }

    /**
     * What the machine says about the roles applied to it, or why that could not be settled -
     * which is not the same as a machine that answered with nothing.
     */
    private suspend fun markerOutcome(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): MarkerOutcome {
        // a machine that is not there took the roles a previous run applied with it, whatever
        // that run said - and there is nothing to read markers off
        val machine =
            runCatching { context.lookup(resource.server) }.getOrElse { return MarkerOutcome.CannotAsk }
                ?: return MarkerOutcome.Known(has_changes)

        // roles that cannot even be assembled cannot be compared; the apply says why
        val roles = runCatching { resource.roles(context) }.getOrElse { return MarkerOutcome.Known(has_changes) }
        val privateKey = runCatching { context.lookup(resource.sshPrivateKey) }.getOrNull() ?: return MarkerOutcome.CannotAsk
        val hostPublicKey =
            runCatching { context.lookup(resource.sshHostPublicKey) }.getOrNull() ?: return MarkerOutcome.CannotAsk

        val markers =
            when (
                val read =
                    markerReader.read(
                        machine,
                        resource.user ?: machine.sshUser,
                        privateKey.value,
                        hostPublicKey.value,
                        markerScope(resource, context),
                    )
            ) {
                is RoleMarkerReadResult.Markers -> read.markers
                RoleMarkerReadResult.Unreachable -> return MarkerOutcome.CannotAsk
                is RoleMarkerReadResult.WrongHostIdentity -> return MarkerOutcome.WrongHostIdentity(read.host)
            }

        return MarkerOutcome.Known(
            when {
                markers.isEmpty() -> missing
                markers != RoleMarkers.of(roles) -> has_changes
                else -> up_to_date
            },
        )
    }

    /**
     * Where this deployment's markers live on the machine. Several deployments can apply roles to
     * one machine, so the deployment the run belongs to is the scope; a run with nobody to answer
     * to has only the resource to name itself by.
     */
    private fun markerScope(
        resource: AnsibleRoles,
        context: ProvisionerRunContext,
    ) = RoleMarkers.scopeOf(context.attribute<AnsibleRun>()?.deploymentResourceId?.id ?: resource.name)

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
        val sshHostPublicKey = context.ensureLookup(resource.sshHostPublicKey)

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
                Ansible.Host(ip, resource.user ?: serverRuntime.sshUser, keyFile, sshHostPublicKey.value),
                roles,
                httpNotifyUrl = run?.notifyUrl,
                httpNotifyToken = run?.notifyToken,
                eventMetadata = run?.eventMetadata().orEmpty(),
                // recorded on the machine as the last thing this run does, so the next diff can
                // read back what was applied to it
                markerScope = markerScope(resource, context),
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
