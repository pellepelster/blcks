package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.api.DestroyableResourceProvisioner
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ProvisionerRunContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.RunCancellation
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.attribute
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.ensureLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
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

@Component
class AnsibleRolesProvisioner(
    private val ansible: Ansible,
    private val markerReader: RoleMarkerReader,
) : ResourceLookupProvider<AnsibleRolesLookup, AnsibleRolesRuntime>,
    ResourceProvisioner<AnsibleRoles, AnsibleRolesRuntime, AnsibleRolesLookup>,
    DestroyableResourceProvisioner<AnsibleRolesLookup> {
    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: AnsibleRolesLookup,
        context: ProvisionerLookupContext,
    ): AnsibleRolesRuntime? = null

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

    private sealed interface MarkerOutcome {
        data class Known(
            val status: ResourceDiffStatus,
        ) : MarkerOutcome

        data object CannotAsk : MarkerOutcome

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

    private suspend fun markerOutcome(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): MarkerOutcome {
        val machine =
            runCatching { context.lookup(resource.server) }.getOrElse { return MarkerOutcome.CannotAsk }
                ?: return MarkerOutcome.Known(has_changes)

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
                markers != RoleMarkers.of(roles, ansible.roleContent) -> has_changes
                else -> up_to_date
            },
        )
    }

    private fun markerScope(
        resource: AnsibleRoles,
        context: ProvisionerRunContext,
    ) = RoleMarkers.scopeOf(context.attribute<AnsibleRun>()?.deploymentResourceId?.id ?: resource.name)

    override suspend fun apply(
        resource: AnsibleRoles,
        context: ProvisionerApplyContext,
    ): Result<AnsibleRolesRuntime> {
        val roles =
            runCatching { resource.roles(context) }
                .getOrElse { return Error("assembling the roles for ${resource.server.logText()} failed: ${it.message}") }

        val serverRuntime = context.ensureLookup(resource.server)
        val sshPrivateKey = context.ensureLookup(resource.sshPrivateKey)
        val sshHostPublicKey = context.ensureLookup(resource.sshHostPublicKey)
        val run = context.attribute<AnsibleRun>()
        val isCancelled = context.cancellation()

        return onMachine(resource, serverRuntime, sshPrivateKey.value, sshHostPublicKey.value, isCancelled) { host ->
            try {
                logger.info { "applying roles ${roles.map { it.name }} to ${resource.server.logText()} (${host.host})" }
                ansible.applyRoles(
                    host,
                    roles,
                    httpNotifyUrl = run?.notifyUrl,
                    httpNotifyToken = run?.notifyToken,
                    eventMetadata = run?.eventMetadata().orEmpty(),
                    markerScope = markerScope(resource, context),
                    isCancelled = isCancelled,
                    log = playbookLog(resource),
                )

                Success(AnsibleRolesRuntime(roles.map { it.name }))
            } catch (e: Exception) {
                Error("applying roles to ${resource.server.logText()} failed: ${e.message}")
            }
        }
    }

    override val destroysWithoutLookup = true

    override suspend fun destroy(
        lookup: AnsibleRolesLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        val resource = lookup.resource
        if (resource == null) {
            logger.error { "${lookup.logText()} carries no resource, so there is nothing to remove the roles from" }
            return false
        }

        val serverRuntime = context.lookup(resource.server)
        if (serverRuntime == null) {
            if (resource.holdsData) {
                logger.error {
                    "${resource.server.logText()} is gone, but ${lookup.logText()} holds data its removal secures; " +
                        "the removal waits until the machine is back"
                }
                return false
            }

            logger.info { "${resource.server.logText()} is gone and took ${lookup.logText()} with it" }
            return true
        }

        val roles =
            runCatching { resource.roles(context) }
                .getOrElse {
                    logger.error(it) { "assembling the roles for ${resource.server.logText()} failed" }
                    return false
                }

        val sshPrivateKey = context.ensureLookup(resource.sshPrivateKey)
        val sshHostPublicKey = context.ensureLookup(resource.sshHostPublicKey)
        val run = context.attribute<AnsibleRun>()
        val isCancelled = context.cancellation()

        val result =
            onMachine(resource, serverRuntime, sshPrivateKey.value, sshHostPublicKey.value, isCancelled) { host ->
                logger.info { "removing roles ${roles.map { it.name }} from ${resource.server.logText()} (${host.host})" }
                ansible.removeRoles(
                    host,
                    roles,
                    httpNotifyUrl = run?.notifyUrl,
                    httpNotifyToken = run?.notifyToken,
                    eventMetadata = run?.eventMetadata().orEmpty(),
                    markerScope = markerScope(resource, context),
                    isCancelled = isCancelled,
                    log = playbookLog(resource),
                )
                Success(Unit)
            }

        return when (result) {
            is Error<Unit> -> {
                logger.error { "removing roles from ${resource.server.logText()} failed: ${result.error}" }
                false
            }

            is Success<Unit> -> true
        }
    }

    private fun playbookLog(resource: AnsibleRoles): (String) -> Unit = { line -> logger.info { "[${resource.server.name}] $line" } }

    private fun <T> onMachine(
        resource: AnsibleRoles,
        serverRuntime: ServerResourceRuntime,
        sshPrivateKey: String,
        sshHostPublicKey: String,
        isCancelled: () -> Boolean,
        block: (Ansible.Host) -> Result<T>,
    ): Result<T> {
        val ip = serverRuntime.ipAddress ?: return Error("${resource.server.logText()} has no ip address")

        if (!awaitSsh(ip, serverRuntime.sshPort, resource.server.logText(), isCancelled)) {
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
            keyFile.writeText(sshPrivateKey)
            block(Ansible.Host(ip, resource.user ?: serverRuntime.sshUser, keyFile, sshHostPublicKey))
        } catch (e: Exception) {
            Error("run against ${resource.server.logText()} failed: ${e.message}")
        } finally {
            keyFile.deleteIfExists()
        }
    }

    private fun awaitSsh(
        host: String,
        port: Int,
        logText: String,
        isCancelled: () -> Boolean,
    ): Boolean {
        val deadline = Instant.now().plus(SSH_WAIT)
        var reported = false

        while (Instant.now().isBefore(deadline) && !isCancelled()) {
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

    private fun ProvisionerRunContext.cancellation(): () -> Boolean {
        val cancellation = attribute<RunCancellation>()
        return { cancellation?.isCancelled() == true }
    }

    override val supportedLookupType: KClass<*> = AnsibleRolesLookup::class

    override val supportedResourceType: KClass<*> = AnsibleRoles::class

    companion object {
        private val SSH_WAIT: Duration = Duration.ofMinutes(5)

        private const val CONNECT_TIMEOUT_MILLIS = 5_000

        private const val POLL_INTERVAL_MILLIS = 2_000L
    }
}
